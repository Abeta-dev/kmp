package cache_test

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sync"
	"testing"
	"time"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/cache"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/snippets"
)

func loadBenchStoreHomePage(b *testing.B) snippets.PageResponse {
	b.Helper()
	path := filepath.Join("..", "..", "..", "testdata", "golden", "store_home.json")
	raw, err := os.ReadFile(path)
	if err != nil {
		b.Fatalf("read store_home.json: %v", err)
	}
	var page snippets.PageResponse
	if err := json.Unmarshal(raw, &page); err != nil {
		b.Fatalf("unmarshal store_home.json: %v", err)
	}
	return page
}

func BenchmarkUpstreamCache_GetScreen_HitSerial(b *testing.B) {
	ctx := context.Background()
	page := loadBenchStoreHomePage(b)

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, _ string) (snippets.PageResponse, error) {
			return snippets.ClonePage(page), nil
		},
		cache.WithTTL(5*time.Minute),
		cache.WithAppVersion("0.9.0"),
	)
	if _, err := repo.GetScreen(ctx, "store-home"); err != nil {
		b.Fatalf("warmup GetScreen: %v", err)
	}

	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		got, err := repo.GetScreen(ctx, "store-home")
		if err != nil || got.PageID != "store-home" {
			b.Fatalf("unexpected GetScreen result: %+v err=%v", got, err)
		}
	}
}

func BenchmarkUpstreamCache_GetScreen_HitParallel(b *testing.B) {
	ctx := context.Background()
	page := loadBenchStoreHomePage(b)

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, _ string) (snippets.PageResponse, error) {
			return snippets.ClonePage(page), nil
		},
		cache.WithTTL(5*time.Minute),
		cache.WithAppVersion("0.9.0"),
	)
	if _, err := repo.GetScreen(ctx, "store-home"); err != nil {
		b.Fatalf("warmup GetScreen: %v", err)
	}

	b.ReportAllocs()
	b.ResetTimer()
	b.RunParallel(func(pb *testing.PB) {
		for pb.Next() {
			got, err := repo.GetScreen(ctx, "store-home")
			if err != nil || got.PageID != "store-home" {
				b.Errorf("unexpected GetScreen result: err=%v", err)
				return
			}
		}
	})
}

func BenchmarkUpstreamCache_Singleflight32(b *testing.B) {
	ctx := context.Background()
	sample := makeTestPage("sf", "Singleflight Bench")

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			p := snippets.ClonePage(sample)
			p.PageID = screenID
			return p, nil
		},
		cache.WithTTL(5*time.Minute),
		cache.WithMaxEntries(64),
		cache.WithAppVersion("0.9.0"),
	)

	const concurrency = 32
	b.ReportAllocs()
	b.ResetTimer()
	for i := range b.N {
		id := fmt.Sprintf("sf-%d", i)
		var wg sync.WaitGroup
		wg.Add(concurrency)
		for range concurrency {
			go func() {
				defer wg.Done()
				if _, err := repo.GetScreen(ctx, id); err != nil {
					b.Errorf("GetScreen(%s): %v", id, err)
				}
			}()
		}
		wg.Wait()
	}
}

func BenchmarkUpstreamCache_BuildManifest_Hit(b *testing.B) {
	ctx := context.Background()
	ids := []string{
		"home", "catalog", "containers", "profile", "form-demo", "fresh-home",
		"store-home", "watch-status", "pay-home", "pay-transfer", "pay-cards", "pay-receipt",
	}

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			return makeTestPage(screenID, "Screen "+screenID), nil
		},
		cache.WithTTL(5*time.Minute),
		cache.WithAppVersion("0.9.0"),
		cache.WithKnownScreens(ids...),
	)
	if _, err := repo.BuildManifest(ctx, "0.9.0"); err != nil {
		b.Fatalf("warmup BuildManifest: %v", err)
	}

	b.ReportAllocs()
	b.ResetTimer()
	for range b.N {
		m, err := repo.BuildManifest(ctx, "0.9.0")
		if err != nil || len(m.Screens) != len(ids) {
			b.Fatalf("unexpected BuildManifest: len=%d err=%v", len(m.Screens), err)
		}
	}
}
