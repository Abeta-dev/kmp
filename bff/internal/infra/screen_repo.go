// Package infra provides concrete repository, action executor, and token catalog
// implementations fulfilling the internal/domain interfaces.
package infra

import (
	"context"
	"maps"
	"slices"
	"sort"

	"github.com/abeta-dev/go-libs/apperror"
	"github.com/abeta-dev/kmp/bff/internal/domain"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/actions"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/atoms"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/snippets"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/theming"
)

// InMemoryScreenRepository serves built-in rich SDUI sample screens with
// one-time startup normalization and precomputed O(1) manifest metadata.
type InMemoryScreenRepository struct {
	screens           map[string]snippets.PageResponse
	normalizedScreens map[string]snippets.PageResponse
	sortedIDs         []string
	manifestScreens   map[string]snippets.ScreenVersionMeta
}

var (
	_ domain.ScreenRepository         = (*InMemoryScreenRepository)(nil)
	_ domain.ManifestProvider         = (*InMemoryScreenRepository)(nil)
	_ domain.NormalizedScreenProvider = (*InMemoryScreenRepository)(nil)
)

// NewInMemoryScreenRepository initializes the repository with built-in sample screens
// ("home", "catalog", "containers", "profile", "form-demo", "fresh-home", "store-home", "watch-status")
// and Abeta Pay fintech vertical screens ("pay-home", "pay-transfer", "pay-cards", "pay-receipt"),
// pre-normalizing component IDs, ETags, page versions, and manifest metadata once at startup.
func NewInMemoryScreenRepository() *InMemoryScreenRepository {
	raw := map[string]snippets.PageResponse{
		"home":         buildHomeScreen(),
		"catalog":      buildCatalogScreen(),
		"containers":   buildContainersScreen(),
		"profile":      buildProfileScreen(),
		"form-demo":    buildFormDemoScreen(),
		"fresh-home":   buildFreshHomeScreen(),
		"store-home":   buildStoreHomeScreen(),
		"watch-status": buildWatchStatusScreen(),
		"pay-home":     buildPayHomeScreen(),
		"pay-transfer": buildPayTransferScreen(),
		"pay-cards":    buildPayCardsScreen(),
		"pay-receipt":  buildPayReceiptScreen(),
	}

	sortedIDs := make([]string, 0, len(raw))
	for id := range raw {
		sortedIDs = append(sortedIDs, id)
	}
	sort.Strings(sortedIDs)

	normalized := make(map[string]snippets.PageResponse, len(raw))
	manifestScreens := make(map[string]snippets.ScreenVersionMeta, len(raw))
	for _, id := range sortedIDs {
		norm := snippets.ClonePage(raw[id])
		snippets.EnsureComponentIDs(&norm)
		if etag, err := snippets.ComputePageETag(norm); err == nil {
			norm.ETag = etag
			norm.PageVersion = snippets.DerivePageVersion(etag)
		}
		normalized[id] = norm
		manifestScreens[id] = snippets.ScreenVersionMeta{
			Version: norm.PageVersion,
			ETag:    norm.ETag,
		}
	}

	return &InMemoryScreenRepository{
		screens:           raw,
		normalizedScreens: normalized,
		sortedIDs:         sortedIDs,
		manifestScreens:   manifestScreens,
	}
}

// GetScreen returns a deep-cloned PageResponse for screenID or apperror.NotFound if unknown.
func (r *InMemoryScreenRepository) GetScreen(_ context.Context, screenID string) (snippets.PageResponse, error) {
	page, ok := r.screens[screenID]
	if !ok {
		return snippets.PageResponse{}, apperror.NotFound("screen not found: " + screenID)
	}
	return snippets.ClonePage(page), nil
}

// GetNormalizedScreen returns a deep-cloned, pre-normalized PageResponse (with deterministic
// component IDs, quoted SHA-256 ETag, and derived page version) in O(1) without per-request hashing.
func (r *InMemoryScreenRepository) GetNormalizedScreen(_ context.Context, screenID string) (snippets.PageResponse, error) {
	page, ok := r.normalizedScreens[screenID]
	if !ok {
		return snippets.PageResponse{}, apperror.NotFound("screen not found: " + screenID)
	}
	return snippets.ClonePage(page), nil
}

// ListScreenIDs returns a sorted slice of available screen identifiers.
func (r *InMemoryScreenRepository) ListScreenIDs(_ context.Context) ([]string, error) {
	return slices.Clone(r.sortedIDs), nil
}

// BuildManifest returns a cloned precomputed ScreenManifestResponse in O(1) with zero
// per-request JSON marshaling or decoding.
func (r *InMemoryScreenRepository) BuildManifest(ctx context.Context, appVersion string) (snippets.ScreenManifestResponse, error) {
	if err := ctx.Err(); err != nil {
		return snippets.ScreenManifestResponse{}, apperror.Unavailable("request cancelled: " + err.Error())
	}
	screens := make(map[string]snippets.ScreenVersionMeta, len(r.manifestScreens))
	maps.Copy(screens, r.manifestScreens)
	return snippets.ScreenManifestResponse{
		AppVersion:        appVersion,
		SduiSchemaVersion: snippets.DefaultSduiSchemaVersion,
		Screens:           screens,
	}, nil
}

func cardLayout() atoms.LayoutConfig {
	return atoms.LayoutConfig{
		Padding:      atoms.UniformSpacing(theming.SpacingLG.Dp()),
		Margin:       atoms.SymmetricSpacing(theming.SpacingLG.Dp(), theming.SpacingXS.Dp()),
		BgColor:      atoms.ColorRef(theming.ColorSurfacePrimary),
		CornerRadius: atoms.UniformRadius(theming.RadiusMD.Dp()),
		Border: &atoms.BorderSpec{
			WidthDp: 1,
			Color:   *atoms.ColorRef(theming.ColorBorderSubtle),
		},
		FillMaxWidth: atoms.BoolPtr(true),
	}
}

func compactCardLayout() atoms.LayoutConfig {
	return atoms.LayoutConfig{
		Padding:      atoms.UniformSpacing(theming.SpacingMD.Dp()),
		BgColor:      atoms.ColorRef(theming.ColorSurfacePrimary),
		CornerRadius: atoms.UniformRadius(theming.RadiusMD.Dp()),
		Border: &atoms.BorderSpec{
			WidthDp: 1,
			Color:   *atoms.ColorRef(theming.ColorBorderSubtle),
		},
		FillMaxWidth: atoms.BoolPtr(true),
	}
}

func backNavigationIcon(actionID string) atoms.IconAtom {
	backAct := actions.NewBackPressAction(actionID, actions.BackPressPayload{Steps: 1})
	backIcon := atoms.NewIcon("arrow_back", 22, theming.ColorTextPrimary)
	backIcon.ContentDescription = "Navigate back"
	backIcon.OnClick = &backAct
	return backIcon
}

func ptrAction(a actions.ActionTrigger) *actions.ActionTrigger {
	return &a
}

func ptrTag(t atoms.TagAtom) *atoms.TagAtom {
	return &t
}
