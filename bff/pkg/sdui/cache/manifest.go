package cache

import (
	"context"
	"fmt"
	"strings"
	"time"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/snippets"
)

// BuildManifest returns a deterministic ScreenManifestResponse in O(1) from cached metadata
// once known screens have been populated, coalescing cold manifest assembly per (scope, appVersion).
func (r *UpstreamCachedScreenRepository) BuildManifest(ctx context.Context, appVersion string) (snippets.ScreenManifestResponse, error) {
	if err := ctx.Err(); err != nil {
		return snippets.ScreenManifestResponse{}, err
	}
	scope := r.resolveScope(ctx)
	ver := strings.TrimSpace(appVersion)
	if ver == "" {
		ver = r.appVersion
	}
	mKey := manifestKey{scope: scope, appVersion: ver}

	if cached, ok := r.getCachedManifest(mKey); ok {
		return cached, nil
	}

	sfKey := scope + "\x00" + ver
	buildBaseCtx := context.WithoutCancel(ctx)
	ch := r.manifestGroup.DoChan(sfKey, func() (val any, err error) {
		defer func() {
			if p := recover(); p != nil {
				val = snippets.ScreenManifestResponse{}
				err = fmt.Errorf("cache: manifest build panic: %v", p)
			}
		}()

		if cached, ok := r.getCachedManifest(mKey); ok {
			return cached, nil
		}

		// Capture invalidation and structural generations BEFORE building so any
		// concurrent invalidation or screen-registry mutation prevents stale write-back.
		invGenBefore := r.invalidationGen.Load()
		structGenBefore := r.structureGen.Load()

		ids, err := r.ListScreenIDs(buildBaseCtx)
		if err != nil {
			return snippets.ScreenManifestResponse{}, err
		}

		screens := make(map[string]snippets.ScreenVersionMeta, len(ids))
		var earliestExpiry time.Time

		for _, id := range ids {
			meta, exp, ok := r.getCachedMeta(cacheKey{scope: scope, screenID: id})
			if !ok {
				page, err := r.GetScreen(buildBaseCtx, id)
				if err != nil {
					return snippets.ScreenManifestResponse{}, err
				}
				meta, exp, ok = r.getCachedMeta(cacheKey{scope: scope, screenID: id})
				if !ok {
					// Evicted immediately or invalidated mid-flight: build metadata directly from page.
					meta = snippets.ScreenVersionMeta{
						Version:          page.PageVersion,
						ETag:             page.ETag,
						UpdatedAtEpochMs: snippets.Int64Ptr(r.now().UnixMilli()),
					}
					exp = r.now().Add(r.ttl)
				}
			}
			screens[id] = meta
			if earliestExpiry.IsZero() || exp.Before(earliestExpiry) {
				earliestExpiry = exp
			}
		}

		if earliestExpiry.IsZero() {
			earliestExpiry = r.now().Add(r.ttl)
		}

		manifest := snippets.ScreenManifestResponse{
			AppVersion:        ver,
			SduiSchemaVersion: r.schemaVersion,
			Screens:           screens,
		}

		r.mu.Lock()
		if r.invalidationGen.Load() == invGenBefore && r.structureGen.Load() == structGenBefore {
			finalGen := r.manifestGen.Load()
			r.putManifestLocked(mKey, finalGen, earliestExpiry, cloneManifest(manifest))
		}
		r.mu.Unlock()

		return manifest, nil
	})

	select {
	case <-ctx.Done():
		return snippets.ScreenManifestResponse{}, ctx.Err()
	case res := <-ch:
		if res.Err != nil {
			return snippets.ScreenManifestResponse{}, res.Err
		}
		return cloneManifest(res.Val.(snippets.ScreenManifestResponse)), nil
	}
}

func (r *UpstreamCachedScreenRepository) getCachedManifest(mKey manifestKey) (snippets.ScreenManifestResponse, bool) {
	now := r.now()
	curGen := r.manifestGen.Load()
	r.mu.Lock()
	snap, ok := r.manifests[mKey]
	if !ok {
		r.mu.Unlock()
		return snippets.ScreenManifestResponse{}, false
	}
	if snap.generation != curGen || !now.Before(snap.expiresAt) {
		r.removeManifestLocked(snap)
		r.mu.Unlock()
		return snippets.ScreenManifestResponse{}, false
	}
	r.manifestLRU.MoveToFront(snap.elem)
	manifest := snap.manifest
	r.mu.Unlock()
	return cloneManifest(manifest), true
}

func (r *UpstreamCachedScreenRepository) putManifestLocked(mKey manifestKey, gen uint64, expiresAt time.Time, manifest snippets.ScreenManifestResponse) {
	now := r.now()
	if existing, ok := r.manifests[mKey]; ok {
		existing.generation = gen
		existing.expiresAt = expiresAt
		existing.manifest = manifest
		r.manifestLRU.MoveToFront(existing.elem)
		return
	}

	if len(r.manifests) >= r.maxManifestEntries {
		r.evictExpiredManifestsLocked(now, gen)
	}
	for len(r.manifests) >= r.maxManifestEntries {
		back := r.manifestLRU.Back()
		if back == nil {
			break
		}
		r.removeManifestLocked(back.Value.(*manifestSnapshot))
	}

	snap := &manifestSnapshot{
		key:        mKey,
		generation: gen,
		expiresAt:  expiresAt,
		manifest:   manifest,
	}
	snap.elem = r.manifestLRU.PushFront(snap)
	r.manifests[mKey] = snap
}

func (r *UpstreamCachedScreenRepository) evictExpiredManifestsLocked(now time.Time, curGen uint64) {
	for el := r.manifestLRU.Back(); el != nil; {
		prev := el.Prev()
		snap := el.Value.(*manifestSnapshot)
		if snap.generation != curGen || !now.Before(snap.expiresAt) {
			r.removeManifestLocked(snap)
		}
		el = prev
	}
}

func (r *UpstreamCachedScreenRepository) removeManifestLocked(snap *manifestSnapshot) {
	delete(r.manifests, snap.key)
	if snap.elem != nil {
		r.manifestLRU.Remove(snap.elem)
		snap.elem = nil
	}
}

func (r *UpstreamCachedScreenRepository) clearManifestsLocked() {
	clear(r.manifests)
	r.manifestLRU.Init()
}

func cloneManifest(m snippets.ScreenManifestResponse) snippets.ScreenManifestResponse {
	out := m
	if m.Screens != nil {
		out.Screens = make(map[string]snippets.ScreenVersionMeta, len(m.Screens))
		for k, v := range m.Screens {
			if v.UpdatedAtEpochMs != nil {
				ts := *v.UpdatedAtEpochMs
				v.UpdatedAtEpochMs = &ts
			}
			out.Screens[k] = v
		}
	}
	if m.GeneratedAtEpochMs != nil {
		v := *m.GeneratedAtEpochMs
		out.GeneratedAtEpochMs = &v
	}
	return out
}
