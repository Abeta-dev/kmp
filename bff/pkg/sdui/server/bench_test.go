package server_test

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/server"
	"github.com/gin-gonic/gin"
)

func loadStoreHomeBytes(b *testing.B) []byte {
	b.Helper()
	path := filepath.Join("..", "..", "..", "testdata", "golden", "store_home.json")
	raw, err := os.ReadFile(path)
	if err != nil {
		b.Fatalf("read store_home.json: %v", err)
	}
	return raw
}

func BenchmarkETagMiddleware_PresetHit304(b *testing.B) {
	payload := loadStoreHomeBytes(b)
	const presetTag = `"bench-store-home-etag-v1"`

	r := gin.New()
	r.Use(server.ETagMiddleware(server.ETagConfig{AppVersion: "0.9.0"}))
	r.GET("/screen", func(c *gin.Context) {
		c.Header("ETag", presetTag)
		c.Data(http.StatusOK, "application/json", payload)
	})

	req := httptest.NewRequest(http.MethodGet, "/screen", nil)
	req.Header.Set("If-None-Match", presetTag)
	req.Header.Set("X-Client-App-Version", "0.9.0")

	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		w := httptest.NewRecorder()
		r.ServeHTTP(w, req)
		if w.Code != http.StatusNotModified {
			b.Fatalf("expected 304, got %d", w.Code)
		}
	}
}

func BenchmarkETagMiddleware_PresetMiss200(b *testing.B) {
	payload := loadStoreHomeBytes(b)
	const presetTag = `"bench-store-home-etag-v1"`

	r := gin.New()
	r.Use(server.ETagMiddleware(server.ETagConfig{AppVersion: "0.9.0"}))
	r.GET("/screen", func(c *gin.Context) {
		c.Header("ETag", presetTag)
		c.Data(http.StatusOK, "application/json", payload)
	})

	req := httptest.NewRequest(http.MethodGet, "/screen", nil)

	b.SetBytes(int64(len(payload)))
	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		w := httptest.NewRecorder()
		r.ServeHTTP(w, req)
		if w.Code != http.StatusOK {
			b.Fatalf("expected 200, got %d", w.Code)
		}
	}
}

func BenchmarkETagMiddleware_FallbackCanonicalJSON(b *testing.B) {
	payload := []byte(`{"success":true,"data":{"app_version":"0.9.0","sdui_schema_version":"1.0","screens":{"home":{"version":"v1-abc","etag":"\"abc\""}}},"generated_at_epoch_ms":1735689600000,"request_id":"req-123"}`)

	r := gin.New()
	r.Use(server.ETagMiddleware(server.ETagConfig{AppVersion: "0.9.0"}))
	r.GET("/manifest", func(c *gin.Context) {
		c.Data(http.StatusOK, "application/json; charset=utf-8", payload)
	})

	req := httptest.NewRequest(http.MethodGet, "/manifest", nil)

	b.SetBytes(int64(len(payload)))
	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		w := httptest.NewRecorder()
		r.ServeHTTP(w, req)
		if w.Code != http.StatusOK {
			b.Fatalf("expected 200, got %d", w.Code)
		}
	}
}

func BenchmarkCompressionMiddleware_Brotli_StoreHome(b *testing.B) {
	payload := loadStoreHomeBytes(b)

	r := gin.New()
	r.Use(server.CompressionMiddleware())
	r.GET("/store-home", func(c *gin.Context) {
		c.Data(http.StatusOK, "application/json", payload)
	})

	b.Run("Serial", func(b *testing.B) {
		req := httptest.NewRequest(http.MethodGet, "/store-home", nil)
		req.Header.Set("Accept-Encoding", "br")
		b.SetBytes(int64(len(payload)))
		b.ReportAllocs()
		b.ResetTimer()
		for range b.N {
			w := httptest.NewRecorder()
			r.ServeHTTP(w, req)
			if w.Code != http.StatusOK || w.Header().Get("Content-Encoding") != "br" {
				b.Fatalf("expected 200 br, got %d enc=%q", w.Code, w.Header().Get("Content-Encoding"))
			}
		}
	})

	b.Run("Parallel", func(b *testing.B) {
		b.SetBytes(int64(len(payload)))
		b.ReportAllocs()
		b.ResetTimer()
		b.RunParallel(func(pb *testing.PB) {
			req := httptest.NewRequest(http.MethodGet, "/store-home", nil)
			req.Header.Set("Accept-Encoding", "br")
			for pb.Next() {
				w := httptest.NewRecorder()
				r.ServeHTTP(w, req)
				if w.Code != http.StatusOK || w.Header().Get("Content-Encoding") != "br" {
					b.Errorf("expected 200 br, got %d enc=%q", w.Code, w.Header().Get("Content-Encoding"))
					return
				}
			}
		})
	})
}

func BenchmarkCompressionMiddleware_Gzip_StoreHome(b *testing.B) {
	payload := loadStoreHomeBytes(b)

	r := gin.New()
	r.Use(server.CompressionMiddleware())
	r.GET("/store-home", func(c *gin.Context) {
		c.Data(http.StatusOK, "application/json", payload)
	})

	b.Run("Serial", func(b *testing.B) {
		req := httptest.NewRequest(http.MethodGet, "/store-home", nil)
		req.Header.Set("Accept-Encoding", "gzip")
		b.SetBytes(int64(len(payload)))
		b.ReportAllocs()
		b.ResetTimer()
		for range b.N {
			w := httptest.NewRecorder()
			r.ServeHTTP(w, req)
			if w.Code != http.StatusOK || w.Header().Get("Content-Encoding") != "gzip" {
				b.Fatalf("expected 200 gzip, got %d enc=%q", w.Code, w.Header().Get("Content-Encoding"))
			}
		}
	})

	b.Run("Parallel", func(b *testing.B) {
		b.SetBytes(int64(len(payload)))
		b.ReportAllocs()
		b.ResetTimer()
		b.RunParallel(func(pb *testing.PB) {
			req := httptest.NewRequest(http.MethodGet, "/store-home", nil)
			req.Header.Set("Accept-Encoding", "gzip")
			for pb.Next() {
				w := httptest.NewRecorder()
				r.ServeHTTP(w, req)
				if w.Code != http.StatusOK || w.Header().Get("Content-Encoding") != "gzip" {
					b.Errorf("expected 200 gzip, got %d enc=%q", w.Code, w.Header().Get("Content-Encoding"))
					return
				}
			}
		})
	})
}
