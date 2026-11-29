package handler_test

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/abeta-dev/go-libs/ginmw"
	"github.com/abeta-dev/kmp/bff/internal/handler"
	"github.com/abeta-dev/kmp/bff/internal/infra"
	"github.com/abeta-dev/kmp/bff/internal/usecase"
	"github.com/gin-gonic/gin"
)

func newBenchRouter() *gin.Engine {
	repo := infra.NewInMemoryScreenRepository()
	exec := infra.NewDefaultActionExecutor()
	catalog := infra.NewStaticTokenCatalogProvider("1.0.0")
	analyticsStore := infra.NewInMemoryAnalyticsStore(100)

	return handler.NewRouter(handler.RouterConfig{
		ServiceName:       "abeta-sdui-bff-bench",
		AppVersion:        "0.9.0",
		Logger:            slog.New(slog.NewJSONHandler(io.Discard, nil)),
		AllowedOrigins:    []string{"https://app.abeta.dev"},
		Metrics:           &ginmw.MetricsTracker{},
		ScreenService:     usecase.NewScreenServiceWithVersion(repo, "0.9.0"),
		ActionService:     usecase.NewActionService(exec),
		CatalogService:    usecase.NewCatalogService(catalog),
		AnalyticsService:  usecase.NewAnalyticsService(analyticsStore),
		EnableCompression: true,
		EnableETag:        true,
	})
}

func BenchmarkRouter_GetScreen_StoreHome_Br200(b *testing.B) {
	r := newBenchRouter()
	req := httptest.NewRequest(http.MethodGet, "/api/v1/screens/store-home", nil)
	req.Header.Set("Accept-Encoding", "br")

	// Warmup to verify status and measure payload size.
	wWarm := httptest.NewRecorder()
	r.ServeHTTP(wWarm, req)
	if wWarm.Code != http.StatusOK || wWarm.Header().Get("Content-Encoding") != "br" {
		b.Fatalf("warmup failed: status=%d enc=%q", wWarm.Code, wWarm.Header().Get("Content-Encoding"))
	}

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

func BenchmarkRouter_GetScreen_StoreHome_304(b *testing.B) {
	r := newBenchRouter()
	wInit := httptest.NewRecorder()
	reqInit := httptest.NewRequest(http.MethodGet, "/api/v1/screens/store-home", nil)
	reqInit.Header.Set("Accept-Encoding", "br")
	r.ServeHTTP(wInit, reqInit)
	etag := wInit.Header().Get("ETag")
	if wInit.Code != http.StatusOK || etag == "" {
		b.Fatalf("warmup failed: status=%d etag=%q", wInit.Code, etag)
	}

	req304 := httptest.NewRequest(http.MethodGet, "/api/v1/screens/store-home", nil)
	req304.Header.Set("Accept-Encoding", "br")
	req304.Header.Set("If-None-Match", etag)
	req304.Header.Set("X-Client-App-Version", "0.9.0")

	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		w := httptest.NewRecorder()
		r.ServeHTTP(w, req304)
		if w.Code != http.StatusNotModified {
			b.Fatalf("expected 304, got %d", w.Code)
		}
	}
}

func BenchmarkRouter_GetManifest_200(b *testing.B) {
	r := newBenchRouter()
	req := httptest.NewRequest(http.MethodGet, "/api/v1/screens/manifest", nil)
	req.Header.Set("Accept-Encoding", "br")

	wWarm := httptest.NewRecorder()
	r.ServeHTTP(wWarm, req)
	if wWarm.Code != http.StatusOK || wWarm.Header().Get("ETag") == "" {
		b.Fatalf("warmup failed: status=%d etag=%q", wWarm.Code, wWarm.Header().Get("ETag"))
	}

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

func BenchmarkRouter_GetManifest_304(b *testing.B) {
	r := newBenchRouter()
	wInit := httptest.NewRecorder()
	reqInit := httptest.NewRequest(http.MethodGet, "/api/v1/screens/manifest", nil)
	reqInit.Header.Set("Accept-Encoding", "br")
	r.ServeHTTP(wInit, reqInit)
	etag := wInit.Header().Get("ETag")
	if wInit.Code != http.StatusOK || etag == "" {
		b.Fatalf("warmup failed: status=%d etag=%q", wInit.Code, etag)
	}

	req304 := httptest.NewRequest(http.MethodGet, "/api/v1/screens/manifest", nil)
	req304.Header.Set("Accept-Encoding", "br")
	req304.Header.Set("If-None-Match", etag)
	req304.Header.Set("X-Client-App-Version", "0.9.0")

	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		w := httptest.NewRecorder()
		r.ServeHTTP(w, req304)
		if w.Code != http.StatusNotModified {
			b.Fatalf("expected 304, got %d", w.Code)
		}
	}
}
