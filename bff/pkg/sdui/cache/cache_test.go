package cache_test

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/actions"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/atoms"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/cache"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/snippets"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/theming"
)

type tenantCtxKey struct{}

func makeTestPage(id, title string) snippets.PageResponse {
	return snippets.NewPage(id, title).
		AddSnippet(snippets.NewHeaderSnippet("", atoms.NewText(title, theming.TypographyTitleLarge, theming.ColorTextPrimary)).Build()).
		Build()
}

func TestUpstreamCachedScreenRepository_SingleflightAndMetadata(t *testing.T) {
	ctx := context.Background()
	var calls atomic.Int32
	gate := make(chan struct{})

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			calls.Add(1)
			<-gate
			return makeTestPage(screenID, "Home "+screenID), nil
		},
		cache.WithTTL(2*time.Minute),
		cache.WithMaxEntries(16),
		cache.WithAppVersion("0.9.0"),
		cache.WithSchemaVersion("1.0"),
		cache.WithKnownScreens("home", "profile"),
	)

	const workers = 12
	var wg sync.WaitGroup
	pages := make([]snippets.PageResponse, workers)
	errs := make([]error, workers)
	for i := range workers {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			pages[idx], errs[idx] = repo.GetScreen(ctx, "home")
		}(i)
	}

	// Allow all workers to enter singleflight before releasing gate.
	time.Sleep(25 * time.Millisecond)
	close(gate)
	wg.Wait()

	if calls.Load() != 1 {
		t.Fatalf("expected singleflight to coalesce %d concurrent fetches into 1 call, got %d", workers, calls.Load())
	}
	for i := range workers {
		if errs[i] != nil {
			t.Fatalf("worker %d failed: %v", i, errs[i])
		}
		p := pages[i]
		if p.PageID != "home" || p.AppVersion != "0.9.0" || p.ETag == "" || p.PageVersion == "" {
			t.Fatalf("worker %d missing stamped metadata: %+v", i, p)
		}
		if len(p.Snippets) != 1 || p.Snippets[0].SnippetID != "home.snippet_0" {
			t.Fatalf("expected EnsureComponentIDs to stamp deterministic snippet ID, got %+v", p.Snippets)
		}
	}

	// Subsequent hit must not call fetcher again
	hit, err := repo.GetScreen(ctx, "home")
	if err != nil || hit.ETag != pages[0].ETag || calls.Load() != 1 {
		t.Fatalf("expected cache hit without refetch, calls=%d err=%v", calls.Load(), err)
	}
}

func TestUpstreamCachedScreenRepository_ScopesAndManifestO1AndInvalidations(t *testing.T) {
	now := time.Date(2026, 11, 25, 10, 0, 0, 0, time.UTC)
	var mu sync.Mutex
	clock := func() time.Time {
		mu.Lock()
		defer mu.Unlock()
		return now
	}
	advance := func(d time.Duration) {
		mu.Lock()
		now = now.Add(d)
		mu.Unlock()
	}

	var fetchCalls atomic.Int32
	versionTag := atomic.Int32{}
	versionTag.Store(1)

	repo := cache.NewUpstreamCachedScreenRepository(
		func(ctx context.Context, screenID string) (snippets.PageResponse, error) {
			fetchCalls.Add(1)
			tenant, _ := ctx.Value(tenantCtxKey{}).(string)
			return makeTestPage(screenID, fmt.Sprintf("%s-%s-v%d", tenant, screenID, versionTag.Load())), nil
		},
		cache.WithTTL(time.Minute),
		cache.WithAppVersion("0.9.0"),
		cache.WithClock(clock),
		cache.WithScopeKeyFunc(func(ctx context.Context) string {
			v, _ := ctx.Value(tenantCtxKey{}).(string)
			return v
		}),
	)

	repo.RegisterScreen("home", "core", "public")
	repo.RegisterScreen("pay-home", "fintech")
	repo.RegisterScreen("pay-cards", "fintech")
	repo.RegisterScreen("  ", "ignored")

	ctxA := context.WithValue(context.Background(), tenantCtxKey{}, "tenantA")
	ctxB := context.WithValue(context.Background(), tenantCtxKey{}, "tenantB")

	ids, err := repo.ListScreenIDs(ctxA)
	if err != nil || len(ids) != 3 || ids[0] != "home" || ids[1] != "pay-cards" || ids[2] != "pay-home" {
		t.Fatalf("unexpected ListScreenIDs: %v (err=%v)", ids, err)
	}

	// First BuildManifest fetches the 3 uncached screens for tenantA
	m1, err := repo.BuildManifest(ctxA, "")
	if err != nil {
		t.Fatalf("BuildManifest(tenantA) failed: %v", err)
	}
	if m1.AppVersion != "0.9.0" || m1.SduiSchemaVersion != snippets.DefaultSduiSchemaVersion || len(m1.Screens) != 3 {
		t.Fatalf("unexpected manifest m1: %+v", m1)
	}
	if fetchCalls.Load() != 3 {
		t.Fatalf("expected 3 initial fetches for manifest, got %d", fetchCalls.Load())
	}

	// Second BuildManifest is O(1) with ZERO fetches
	m2, err := repo.BuildManifest(ctxA, "")
	if err != nil || fetchCalls.Load() != 3 {
		t.Fatalf("expected O(1) BuildManifest without refetches, calls=%d err=%v", fetchCalls.Load(), err)
	}
	if m2.Screens["home"].ETag != m1.Screens["home"].ETag {
		t.Fatalf("manifest ETag mismatch on cached hit: %s vs %s", m2.Screens["home"].ETag, m1.Screens["home"].ETag)
	}

	// Separate scope (tenantB) gets distinct content and does not collide with tenantA
	mB, err := repo.BuildManifest(ctxB, "1.2.0")
	if err != nil {
		t.Fatalf("BuildManifest(tenantB) failed: %v", err)
	}
	if mB.AppVersion != "1.2.0" || mB.Screens["home"].ETag == m1.Screens["home"].ETag {
		t.Fatalf("expected tenantB distinct ETag & appVersion, got %+v", mB)
	}
	if fetchCalls.Load() != 6 {
		t.Fatalf("expected 6 total fetches across both tenants, got %d", fetchCalls.Load())
	}

	// Invalidate single screen bumps generation and refetches only that screen
	genBefore := repo.ManifestGeneration()
	versionTag.Store(2)
	repo.Invalidate("home")
	if repo.ManifestGeneration() <= genBefore {
		t.Fatal("expected Invalidate to increment ManifestGeneration")
	}
	m3, err := repo.BuildManifest(ctxA, "")
	if err != nil {
		t.Fatalf("BuildManifest after Invalidate(home): %v", err)
	}
	if fetchCalls.Load() != 7 {
		t.Fatalf("expected only 1 refetch after Invalidate(home), got total=%d", fetchCalls.Load())
	}
	if m3.Screens["home"].ETag == m1.Screens["home"].ETag {
		t.Fatal("expected updated ETag for invalidated home screen")
	}
	if m3.Screens["pay-home"].ETag != m1.Screens["pay-home"].ETag {
		t.Fatal("expected untouched pay-home screen to keep cached ETag")
	}

	// InvalidatePrefix("pay-") evicts pay-home and pay-cards only
	genBefore = repo.ManifestGeneration()
	versionTag.Store(3)
	repo.InvalidatePrefix("pay-")
	if repo.ManifestGeneration() <= genBefore {
		t.Fatal("expected InvalidatePrefix to increment ManifestGeneration")
	}
	m4, err := repo.BuildManifest(ctxA, "")
	if err != nil {
		t.Fatalf("BuildManifest after InvalidatePrefix: %v", err)
	}
	if fetchCalls.Load() != 9 {
		t.Fatalf("expected 2 refetches after InvalidatePrefix(pay-), got total=%d", fetchCalls.Load())
	}
	if m4.Screens["pay-home"].ETag == m3.Screens["pay-home"].ETag || m4.Screens["home"].ETag != m3.Screens["home"].ETag {
		t.Fatal("expected only pay-* screens invalidated")
	}

	// InvalidateTag("fintech") evicts pay-home and pay-cards again
	genBefore = repo.ManifestGeneration()
	versionTag.Store(4)
	repo.InvalidateTag("fintech")
	if repo.ManifestGeneration() <= genBefore {
		t.Fatal("expected InvalidateTag to increment ManifestGeneration")
	}
	if _, err := repo.BuildManifest(ctxA, ""); err != nil {
		t.Fatalf("BuildManifest after InvalidateTag: %v", err)
	}
	if fetchCalls.Load() != 11 {
		t.Fatalf("expected 2 refetches after InvalidateTag(fintech), got total=%d", fetchCalls.Load())
	}

	// InvalidateAll clears everything
	genBefore = repo.ManifestGeneration()
	repo.InvalidateAll()
	if repo.ManifestGeneration() <= genBefore {
		t.Fatal("expected InvalidateAll to increment ManifestGeneration")
	}
	if _, err := repo.BuildManifest(ctxA, ""); err != nil {
		t.Fatalf("BuildManifest after InvalidateAll: %v", err)
	}
	if fetchCalls.Load() != 14 {
		t.Fatalf("expected 3 refetches after InvalidateAll, got total=%d", fetchCalls.Load())
	}

	// TTL expiry causes refetch on next GetScreen / BuildManifest
	advance(2 * time.Minute)
	if _, err := repo.GetScreen(ctxA, "home"); err != nil {
		t.Fatalf("GetScreen after TTL expiry: %v", err)
	}
	if fetchCalls.Load() != 15 {
		t.Fatalf("expected refetch after TTL expiry, got %d", fetchCalls.Load())
	}

	// SetKnownScreens replaces registry cleanly
	repo.SetKnownScreens([]string{"home", "fresh-home"})
	ids2, err := repo.ListScreenIDs(ctxA)
	if err != nil || len(ids2) != 2 || ids2[0] != "fresh-home" || ids2[1] != "home" {
		t.Fatalf("unexpected ListScreenIDs after SetKnownScreens: %v (err=%v)", ids2, err)
	}
}

func TestUpstreamCachedScreenRepository_LRUBoundsAndErrors(t *testing.T) {
	ctx := context.Background()
	now := time.Now()
	clock := func() time.Time { return now }

	var calls atomic.Int32
	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			calls.Add(1)
			if screenID == "fail" {
				return snippets.PageResponse{}, errors.New("upstream 503")
			}
			if screenID == "bad-marshal" {
				return snippets.PageResponse{
					PageID:   "bad-marshal",
					Snippets: []snippets.SnippetEnvelope{{SnippetID: "s1", Data: make(chan int)}},
				}, nil
			}
			return makeTestPage(screenID, "Title "+screenID), nil
		},
		cache.WithMaxEntries(2),
		cache.WithTTL(time.Minute),
		cache.WithClock(clock),
	)

	// Error cases: empty ID, nil fetcher, cancelled ctx, upstream error, unmarshalable page
	if _, err := repo.GetScreen(ctx, "   "); !errors.Is(err, cache.ErrEmptyScreenID) {
		t.Fatalf("expected ErrEmptyScreenID, got %v", err)
	}
	nilRepo := cache.NewUpstreamCachedScreenRepository(nil)
	if _, err := nilRepo.GetScreen(ctx, "home"); !errors.Is(err, cache.ErrNilFetcher) {
		t.Fatalf("expected ErrNilFetcher, got %v", err)
	}

	cancelledCtx, cancel := context.WithCancel(ctx)
	cancel()
	if _, err := repo.GetScreen(cancelledCtx, "home"); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled on GetScreen, got %v", err)
	}
	if _, err := repo.ListScreenIDs(cancelledCtx); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled on ListScreenIDs, got %v", err)
	}
	if _, err := repo.BuildManifest(cancelledCtx, ""); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled on BuildManifest, got %v", err)
	}

	if _, err := repo.GetScreen(ctx, "fail"); err == nil {
		t.Fatal("expected upstream error")
	}
	if _, err := repo.GetScreen(ctx, "bad-marshal"); err == nil {
		t.Fatal("expected ETag computation error for unmarshalable page")
	}

	// Bounded LRU eviction with maxEntries=2:
	// Fill s1, s2; touch s1; insert s3 -> s2 evicted, s1 remains cached
	if _, err := repo.GetScreen(ctx, "s1"); err != nil {
		t.Fatalf("GetScreen(s1): %v", err)
	}
	if _, err := repo.GetScreen(ctx, "s2"); err != nil {
		t.Fatalf("GetScreen(s2): %v", err)
	}
	// ListScreenIDs with no knownScreens returns cached IDs in scope
	cachedIDs, err := repo.ListScreenIDs(ctx)
	if err != nil || len(cachedIDs) != 2 || cachedIDs[0] != "s1" || cachedIDs[1] != "s2" {
		t.Fatalf("expected cached IDs [s1, s2], got %v (err=%v)", cachedIDs, err)
	}

	// Touch s1 so s2 becomes LRU
	if _, err := repo.GetScreen(ctx, "s1"); err != nil {
		t.Fatalf("touch s1: %v", err)
	}
	callsBefore := calls.Load()
	if _, err := repo.GetScreen(ctx, "s3"); err != nil {
		t.Fatalf("GetScreen(s3): %v", err)
	}
	// s1 should still be a hit
	if _, err := repo.GetScreen(ctx, "s1"); err != nil {
		t.Fatalf("s1 should remain cached: %v", err)
	}
	if calls.Load() != callsBefore+1 {
		t.Fatalf("expected s1 hit after s3 insert, calls=%d want=%d", calls.Load(), callsBefore+1)
	}
	// s2 was evicted so fetching it causes a refetch
	if _, err := repo.GetScreen(ctx, "s2"); err != nil {
		t.Fatalf("GetScreen(s2) refetch: %v", err)
	}
	if calls.Load() != callsBefore+2 {
		t.Fatalf("expected s2 miss after LRU eviction, calls=%d want=%d", calls.Load(), callsBefore+2)
	}

	// BuildManifest when knownScreens > maxEntries still succeeds cleanly
	repo.SetKnownScreens([]string{"s1", "s2", "s3"})
	m, err := repo.BuildManifest(ctx, "0.9.0")
	if err != nil || len(m.Screens) != 3 {
		t.Fatalf("BuildManifest with knownScreens > maxEntries failed: %+v (err=%v)", m, err)
	}

	// Mid-flight caller cancellation unblocks caller immediately
	blockCh := make(chan struct{})
	slowRepo := cache.NewUpstreamCachedScreenRepository(func(_ context.Context, id string) (snippets.PageResponse, error) {
		<-blockCh
		return makeTestPage(id, "Slow"), nil
	})
	midCtx, midCancel := context.WithCancel(ctx)
	go func() {
		time.Sleep(15 * time.Millisecond)
		midCancel()
	}()
	if _, err := slowRepo.GetScreen(midCtx, "slow"); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled on mid-flight cancel, got %v", err)
	}
	close(blockCh)
}

func TestUpstreamCachedScreenRepository_FetcherPanicRecovery(t *testing.T) {
	ctx := context.Background()
	var shouldPanic atomic.Bool
	shouldPanic.Store(true)
	gate := make(chan struct{})

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			if shouldPanic.Load() {
				<-gate
				panic("boom-in-upstream-fetcher")
			}
			return makeTestPage(screenID, "Recovered "+screenID), nil
		},
		cache.WithTTL(time.Minute),
	)

	const workers = 6
	var wg sync.WaitGroup
	errs := make([]error, workers)
	for i := range workers {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			_, errs[idx] = repo.GetScreen(ctx, "panic-screen")
		}(i)
	}
	time.Sleep(15 * time.Millisecond)
	close(gate)
	wg.Wait()

	for i, err := range errs {
		if err == nil || !strings.Contains(err.Error(), "fetcher panic") {
			t.Fatalf("worker %d expected recovered fetcher panic error, got %v", i, err)
		}
	}

	// Repository remains healthy and subsequent fetch succeeds cleanly.
	shouldPanic.Store(false)
	page, err := repo.GetScreen(ctx, "panic-screen")
	if err != nil || page.PageID != "panic-screen" {
		t.Fatalf("expected recovery after panic, got page=%+v err=%v", page, err)
	}
}

func TestUpstreamCachedScreenRepository_FetchTimeoutCancellation(t *testing.T) {
	ctx := context.Background()
	fetchDone := make(chan error, 1)

	repo := cache.NewUpstreamCachedScreenRepository(
		func(fetchCtx context.Context, _ string) (snippets.PageResponse, error) {
			<-fetchCtx.Done()
			fetchDone <- fetchCtx.Err()
			return snippets.PageResponse{}, fetchCtx.Err()
		},
		cache.WithFetchTimeout(40*time.Millisecond),
	)

	start := time.Now()
	_, err := repo.GetScreen(ctx, "hanging-screen")
	elapsed := time.Since(start)
	if !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("expected context.DeadlineExceeded from fetch timeout, got %v", err)
	}
	if elapsed > 2*time.Second {
		t.Fatalf("fetch timeout took unexpectedly long: %v", elapsed)
	}

	select {
	case innerErr := <-fetchDone:
		if !errors.Is(innerErr, context.DeadlineExceeded) {
			t.Fatalf("expected fetcher ctx DeadlineExceeded, got %v", innerErr)
		}
	case <-time.After(time.Second):
		t.Fatal("fetcher goroutine did not exit after WithFetchTimeout")
	}
}

func TestUpstreamCachedScreenRepository_StaleManifestRaceAndCoalescing(t *testing.T) {
	ctx := context.Background()

	// 1. Mid-flight Invalidate must prevent stale manifest from poisoning r.manifests.
	var version atomic.Int32
	version.Store(1)
	enteredSecond := make(chan struct{})
	releaseSecond := make(chan struct{})
	var secondOnce sync.Once

	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, id string) (snippets.PageResponse, error) {
			if id == "s2" {
				secondOnce.Do(func() {
					close(enteredSecond)
					<-releaseSecond
				})
			}
			return makeTestPage(id, fmt.Sprintf("%s-v%d", id, version.Load())), nil
		},
		cache.WithTTL(time.Minute),
		cache.WithKnownScreens("s1", "s2"),
	)

	var firstManifest snippets.ScreenManifestResponse
	var firstErr error
	var wg sync.WaitGroup
	wg.Add(1)
	go func() {
		defer wg.Done()
		firstManifest, firstErr = repo.BuildManifest(ctx, "0.9.0")
	}()

	<-enteredSecond
	// Invalidate s1 mid-flight while BuildManifest is waiting on s2.
	version.Store(2)
	repo.Invalidate("s1")
	close(releaseSecond)
	wg.Wait()
	if firstErr != nil {
		t.Fatalf("first BuildManifest failed: %v", firstErr)
	}

	// Next BuildManifest MUST NOT receive the stale s1 v1 ETag poisoned into r.manifests.
	freshManifest, err := repo.BuildManifest(ctx, "0.9.0")
	if err != nil {
		t.Fatalf("second BuildManifest failed: %v", err)
	}
	if freshManifest.Screens["s1"].ETag == firstManifest.Screens["s1"].ETag {
		t.Fatalf("stale manifest poisoned cache: s1 ETag stayed %s after mid-flight Invalidate", freshManifest.Screens["s1"].ETag)
	}

	// 2. Mid-flight RegisterScreen (structureGen) must prevent stale manifest write-back.
	enteredStruct := make(chan struct{})
	releaseStruct := make(chan struct{})
	var structOnce sync.Once
	repoStruct := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, id string) (snippets.PageResponse, error) {
			if id == "a" {
				structOnce.Do(func() {
					close(enteredStruct)
					<-releaseStruct
				})
			}
			return makeTestPage(id, "Title "+id), nil
		},
		cache.WithTTL(time.Minute),
		cache.WithKnownScreens("a"),
	)

	wg.Add(1)
	go func() {
		defer wg.Done()
		_, _ = repoStruct.BuildManifest(ctx, "0.9.0")
	}()
	<-enteredStruct
	repoStruct.RegisterScreen("b")
	close(releaseStruct)
	wg.Wait()

	mAfterReg, err := repoStruct.BuildManifest(ctx, "0.9.0")
	if err != nil {
		t.Fatalf("BuildManifest after RegisterScreen failed: %v", err)
	}
	if _, hasB := mAfterReg.Screens["b"]; !hasB {
		t.Fatalf("stale manifest poisoned cache after mid-flight RegisterScreen: %+v", mAfterReg.Screens)
	}

	// 3. Cold BuildManifest coalesces concurrent callers via singleflight.
	var coalCalls atomic.Int32
	coalGate := make(chan struct{})
	repoCoal := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, id string) (snippets.PageResponse, error) {
			coalCalls.Add(1)
			<-coalGate
			return makeTestPage(id, "Coal "+id), nil
		},
		cache.WithTTL(time.Minute),
		cache.WithKnownScreens("home"),
	)
	const callers = 8
	coalErrs := make([]error, callers)
	for i := range callers {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			_, coalErrs[idx] = repoCoal.BuildManifest(ctx, "0.9.0")
		}(i)
	}
	time.Sleep(20 * time.Millisecond)
	close(coalGate)
	wg.Wait()
	for i, cerr := range coalErrs {
		if cerr != nil {
			t.Fatalf("coalesced BuildManifest caller %d failed: %v", i, cerr)
		}
	}
	if coalCalls.Load() != 1 {
		t.Fatalf("expected cold BuildManifest singleflight to fetch once, got %d", coalCalls.Load())
	}
}

func TestUpstreamCachedScreenRepository_BoundedManifestLRUAndExpiry(t *testing.T) {
	now := time.Date(2026, 11, 29, 12, 0, 0, 0, time.UTC)
	var mu sync.Mutex
	clock := func() time.Time {
		mu.Lock()
		defer mu.Unlock()
		return now
	}
	advance := func(d time.Duration) {
		mu.Lock()
		now = now.Add(d)
		mu.Unlock()
	}

	var calls atomic.Int32
	repo := cache.NewUpstreamCachedScreenRepository(
		func(ctx context.Context, id string) (snippets.PageResponse, error) {
			calls.Add(1)
			tenant, _ := ctx.Value(tenantCtxKey{}).(string)
			return makeTestPage(id, tenant+"-"+id), nil
		},
		cache.WithTTL(time.Minute),
		cache.WithMaxEntries(16),
		cache.WithMaxManifestEntries(2),
		cache.WithClock(clock),
		cache.WithKnownScreens("home"),
		cache.WithScopeKeyFunc(func(ctx context.Context) string {
			v, _ := ctx.Value(tenantCtxKey{}).(string)
			return v
		}),
	)

	ctxA := context.WithValue(context.Background(), tenantCtxKey{}, "tA")
	ctxB := context.WithValue(context.Background(), tenantCtxKey{}, "tB")

	// Pre-warm screens so BuildManifest calls exercise r.manifests LRU without putCached clearing manifests.
	if _, err := repo.GetScreen(ctxA, "home"); err != nil {
		t.Fatalf("warm tA home: %v", err)
	}
	if _, err := repo.GetScreen(ctxB, "home"); err != nil {
		t.Fatalf("warm tB home: %v", err)
	}
	if calls.Load() != 2 {
		t.Fatalf("expected 2 warmup fetches, got %d", calls.Load())
	}

	// Fill 3 distinct (scope, appVersion) manifest keys with maxManifestEntries=2.
	// This directly exercises bounded LRU eviction & expiry sweep in putManifestLocked.
	if _, err := repo.BuildManifest(ctxA, "1.0.0"); err != nil {
		t.Fatalf("BuildManifest(tA, 1.0.0): %v", err)
	}
	if _, err := repo.BuildManifest(ctxA, "1.1.0"); err != nil {
		t.Fatalf("BuildManifest(tA, 1.1.0): %v", err)
	}
	// Touch (tA, 1.0.0) so (tA, 1.1.0) becomes LRU.
	if _, err := repo.BuildManifest(ctxA, "1.0.0"); err != nil {
		t.Fatalf("BuildManifest(tA, 1.0.0 touch): %v", err)
	}
	// Inserting (tA, 1.2.0) exceeds maxManifestEntries=2 and evicts LRU (tA, 1.1.0).
	if _, err := repo.BuildManifest(ctxA, "1.2.0"); err != nil {
		t.Fatalf("BuildManifest(tA, 1.2.0): %v", err)
	}
	if _, err := repo.BuildManifest(ctxB, "1.0.0"); err != nil {
		t.Fatalf("BuildManifest(tB, 1.0.0): %v", err)
	}
	if calls.Load() != 2 {
		t.Fatalf("expected zero extra fetches while screens remain warm, got %d", calls.Load())
	}

	// Expiry check on getCachedManifest removes expired snapshot and refetches cleanly.
	advance(2 * time.Minute)
	if _, err := repo.BuildManifest(ctxB, "1.0.0"); err != nil {
		t.Fatalf("BuildManifest(tB expired): %v", err)
	}
	if calls.Load() != 3 {
		t.Fatalf("expected refetch after manifest+entry TTL expiry, got %d", calls.Load())
	}

	// Mid-flight caller cancellation on cold BuildManifest unblocks immediately.
	blockCh := make(chan struct{})
	slowManifestRepo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, id string) (snippets.PageResponse, error) {
			<-blockCh
			return makeTestPage(id, "Slow"), nil
		},
		cache.WithKnownScreens("slow"),
	)
	mCtx, mCancel := context.WithCancel(context.Background())
	go func() {
		time.Sleep(15 * time.Millisecond)
		mCancel()
	}()
	if _, err := slowManifestRepo.BuildManifest(mCtx, "0.9.0"); !errors.Is(err, context.Canceled) {
		t.Fatalf("expected context.Canceled on mid-flight BuildManifest cancel, got %v", err)
	}
	close(blockCh)
}

func TestUpstreamCachedScreenRepository_DeepCloneIsolationUnderRace(t *testing.T) {
	ctx := context.Background()
	repo := cache.NewUpstreamCachedScreenRepository(
		func(_ context.Context, screenID string) (snippets.PageResponse, error) {
			tbTitle := atoms.NewText("Original Toolbar", theming.TypographyTitleLarge, theming.ColorTextPrimary)
			btn := atoms.NewButton("btn_1", "Checkout", "primary", nil)
			retry := int64(2000)
			maxW := 960
			thresh := 2500
			pullAct := actions.NewRefreshPageAction("pull_1", actions.RefreshPagePayload{PageID: screenID})
			loadMore := actions.NewCallAPIAction("more_1", actions.CallAPIPayload{Endpoint: "/more", Method: "GET"})
			return snippets.PageResponse{
				PageID: screenID,
				Title:  "Deep Clone Screen",
				Toolbar: &snippets.ToolbarSpec{
					Title: &tbTitle,
				},
				BottomBar: &snippets.BottomBarSpec{
					PrimaryButton: &btn,
				},
				FloatingCart: &snippets.FloatingCartSpec{
					Label:                      "Cart",
					CTA:                        btn,
					FreeDeliveryThresholdCents: &thresh,
				},
				PageActions: []actions.ActionTrigger{
					actions.NewTrackEventAction("trk_1", actions.TrackEventPayload{EventName: "open"}).
						WithTracking("open", map[string]string{"k": "orig"}),
				},
				Pagination: &snippets.PaginationSpec{
					NextCursor:     "c1",
					HasMore:        true,
					LoadMoreAction: &loadMore,
				},
				PullToRefresh: &pullAct,
				AdaptiveLayout: &snippets.AdaptivePageSpec{
					LayoutMode:          snippets.LayoutModeSplitPane,
					MaxWidthDp:          &maxW,
					SecondarySnippetIDs: []string{"sec_1"},
				},
				Tracking: &atoms.TrackingMeta{
					EventName:  "page_open",
					Properties: map[string]string{"env": "prod"},
				},
				StreamSpec: &snippets.SseStreamSpec{
					Path:        "/api/v1/streams/ai-assistant",
					AutoConnect: true,
					Headers:     map[string]string{"X-Stream": "v1"},
					RetryMs:     &retry,
				},
				Snippets: []snippets.SnippetEnvelope{
					{
						SnippetID:   "map_snip",
						SnippetType: snippets.SnippetTypeCard,
						Data: map[string]any{
							"title": map[string]any{"text": "Original Map"},
							"tags":  []any{"a", "b"},
						},
						Tracking: &atoms.TrackingMeta{
							EventName:  "imp",
							Properties: map[string]string{"slot": "hero"},
						},
					},
					snippets.NewHeaderSnippet("hdr_1", atoms.NewText("Original Header", theming.TypographyTitleMedium, theming.ColorTextPrimary)).Build(),
				},
			}, nil
		},
		cache.WithTTL(time.Minute),
	)

	// Concurrently fetch & aggressively mutate every nested mutable field under -race.
	const workers = 16
	var wg sync.WaitGroup
	for i := range workers {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			p, err := repo.GetScreen(ctx, "deep")
			if err != nil {
				t.Errorf("worker %d GetScreen failed: %v", idx, err)
				return
			}
			// Verify initial values before mutating.
			if p.Toolbar.Title.Text != "Original Toolbar" ||
				p.BottomBar.PrimaryButton.Label != "Checkout" ||
				*p.FloatingCart.FreeDeliveryThresholdCents != 2500 ||
				p.Tracking.Properties["env"] != "prod" ||
				p.StreamSpec.Headers["X-Stream"] != "v1" ||
				*p.StreamSpec.RetryMs != 2000 ||
				p.AdaptiveLayout.SecondarySnippetIDs[0] != "sec_1" ||
				p.PageActions[0].Tracking.Properties["k"] != "orig" {
				t.Errorf("worker %d observed mutated cached data!", idx)
			}
			m := p.Snippets[0].Data.(map[string]any)
			if m["title"].(map[string]any)["text"] != "Original Map" {
				t.Errorf("worker %d observed mutated map snippet data!", idx)
			}

			// Mutate everything on the returned copy.
			p.Toolbar.Title.Text = fmt.Sprintf("Mutated-%d", idx)
			p.BottomBar.PrimaryButton.Label = "Hacked"
			*p.FloatingCart.FreeDeliveryThresholdCents = idx
			p.Tracking.Properties["env"] = fmt.Sprintf("mut-%d", idx)
			p.StreamSpec.Headers["X-Stream"] = fmt.Sprintf("v-%d", idx)
			*p.StreamSpec.RetryMs = int64(idx)
			p.AdaptiveLayout.SecondarySnippetIDs[0] = fmt.Sprintf("mut-%d", idx)
			p.PageActions[0].Tracking.Properties["k"] = "mutated"
			p.PageActions[0].Payload[0] = 'X'
			p.Pagination.LoadMoreAction.ID = "mut"
			p.PullToRefresh.ID = "mut"
			m["title"].(map[string]any)["text"] = fmt.Sprintf("MutMap-%d", idx)
			m["tags"].([]any)[0] = idx
			p.Snippets[0].Tracking.Properties["slot"] = "mut"
		}(i)
	}
	wg.Wait()

	// Final clean read confirms cached entry is 100% untouched.
	clean, err := repo.GetScreen(ctx, "deep")
	if err != nil {
		t.Fatalf("final GetScreen failed: %v", err)
	}
	if clean.Toolbar.Title.Text != "Original Toolbar" ||
		clean.Tracking.Properties["env"] != "prod" ||
		clean.StreamSpec.Headers["X-Stream"] != "v1" ||
		clean.Snippets[0].Data.(map[string]any)["title"].(map[string]any)["text"] != "Original Map" {
		t.Fatalf("cache was corrupted by caller mutation: %+v", clean)
	}
}
