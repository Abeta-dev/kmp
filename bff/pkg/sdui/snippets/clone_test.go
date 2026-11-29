package snippets_test

import (
	"reflect"
	"testing"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/actions"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/atoms"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/snippets"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/theming"
)

func TestClonePage_AllSnippetsAtomsAndChromeIsolated(t *testing.T) {
	act := actions.NewNavigateAction("nav_1", actions.NavigatePayload{Route: "/next"}).
		WithValidations(actions.ValidationRule{FieldID: "f1", Rule: "required", Message: "req"}).
		WithSecondaryActions(actions.NewShowToastAction("t1", actions.ShowToastPayload{Message: "ok"})).
		WithTracking("click", map[string]string{"src": "orig"})

	layout := &atoms.LayoutConfig{
		Padding:      atoms.UniformSpacing(12),
		Margin:       atoms.UniformSpacing(4),
		BgColor:      &atoms.ColorTokenRef{Token: theming.ColorSurfacePrimary, Alpha: atoms.Float64Ptr(0.9)},
		CornerRadius: &atoms.CornerRadiusSpec{All: atoms.IntPtr(8), TopStart: atoms.IntPtr(4), TopEnd: atoms.IntPtr(4), BottomStart: atoms.IntPtr(4), BottomEnd: atoms.IntPtr(4)},
		Border:       &atoms.BorderSpec{WidthDp: 1, Color: atoms.ColorTokenRef{Token: theming.ColorBorderSubtle, Alpha: atoms.Float64Ptr(0.5)}},
		FillMaxWidth: atoms.BoolPtr(true),
	}
	motion := &atoms.MotionSpec{Enter: atoms.MotionTransitionFadeIn, DurationMs: atoms.IntPtr(250)}
	tracking := &atoms.TrackingMeta{EventName: "imp", Properties: map[string]string{"k": "v"}}
	txt := atoms.TextAtom{
		ID:         "txt_1",
		Text:       "Hello",
		Color:      atoms.ColorRef(theming.ColorTextPrimary),
		Typography: &atoms.TypographyTokenRef{Token: theming.TypographyBodyMedium, LetterSpacing: atoms.Float64Ptr(0.2)},
		MaxLines:   atoms.IntPtr(2),
		PrefixIcon: &atoms.IconAtom{Name: "star", SizeDp: atoms.IntPtr(16), Color: atoms.ColorRef(theming.ColorBrandPrimary), OnClick: &act},
		SuffixIcon: &atoms.IconAtom{Name: "chevron"},
		OnClick:    &act,
		Layout:     layout,
	}
	tag := atoms.TagAtom{Label: "NEW", BgColor: atoms.ColorRef(theming.ColorBrandPrimary), Border: layout.Border, Icon: txt.PrefixIcon, Motion: motion}
	btn := atoms.ButtonAtom{ID: "btn_1", Label: "Go", Enabled: atoms.BoolPtr(true), LeadingIcon: txt.PrefixIcon, TrailingIcon: txt.SuffixIcon, OnClick: &act, Layout: layout, Motion: motion}
	img := atoms.ImageAtom{ID: "img_1", URL: "https://cdn.abeta.dev/a.png", WidthDp: atoms.IntPtr(100), HeightDp: atoms.IntPtr(80), CornerRadius: layout.CornerRadius, OnClick: &act}
	av := atoms.AvatarAtom{ID: "av_1", Initials: "AB", SizeDp: atoms.IntPtr(32), BgColor: atoms.ColorRef(theming.ColorBrandPrimary), TextColor: atoms.ColorRef(theming.ColorTextPrimary), OnClick: &act, Layout: layout}
	cd := atoms.CountdownAtom{CountdownID: "cd_1", RemainingSeconds: 90, OnExpire: &act, Motion: motion}
	stepper := atoms.NewStepper("qty", "ADD", 1, &act, &act)
	stepper.Layout = layout
	opt := atoms.OptionItem{ID: "o1", Label: "Opt 1", Enabled: atoms.BoolPtr(true)}
	mp := atoms.NewMediaPager("mp_1", []atoms.ImageAtom{img}, 180)
	mp.AutoAdvanceMs = atoms.IntPtr(3000)
	mp.CornerRadius = layout.CornerRadius
	mp.OnPageClick = &act
	mp.Layout = layout

	allAtomsNode := snippets.ComposedNode{
		NodeID:            "root",
		Kind:              snippets.ComposedNodeColumn,
		SpacingDp:         atoms.IntPtr(8),
		Columns:           atoms.IntPtr(2),
		ColumnsByWidth:    &snippets.ResponsiveColumnsSpec{Compact: atoms.IntPtr(1), Medium: atoms.IntPtr(2), Expanded: atoms.IntPtr(3)},
		Weight:            atoms.Float64Ptr(1.0),
		Text:              &txt,
		Button:            &btn,
		Tag:               &tag,
		Icon:              txt.PrefixIcon,
		Image:             &img,
		Avatar:            &av,
		Progress:          &atoms.ProgressAtom{Kind: "linear", Progress: atoms.Float64Ptr(0.5), Color: atoms.ColorRef(theming.ColorBrandPrimary)},
		Divider:           &atoms.DividerAtom{ThicknessDp: atoms.Float64Ptr(1), Color: atoms.ColorRef(theming.ColorBorderSubtle), InsetStartDp: atoms.IntPtr(8)},
		Spacer:            &atoms.SpacerAtom{WidthDp: atoms.IntPtr(4), HeightDp: atoms.IntPtr(8)},
		Stepper:           &stepper,
		Countdown:         &cd,
		CounterTypography: txt.Typography,
		CounterColor:      txt.Color,
		RadioGroup:        &atoms.RadioGroupAtom{FieldID: "rg", Options: []atoms.OptionItem{opt}, Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		Select:            &atoms.SelectAtom{FieldID: "sel", Options: []atoms.OptionItem{opt}, Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		OtpInput:          &atoms.OtpInputAtom{FieldID: "otp", Length: 6, Enabled: atoms.BoolPtr(true), OnComplete: &act, Layout: layout},
		Chip:              &atoms.ChipAtom{ID: "ch", Label: "Fast", Enabled: atoms.BoolPtr(true), LeadingIcon: txt.PrefixIcon, OnClick: &act, OnRemove: &act, Layout: layout},
		SegmentedControl:  &atoms.SegmentedControlAtom{FieldID: "seg", Options: []atoms.OptionItem{opt}, Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		Rating:            &atoms.RatingAtom{ID: "rt", Value: 4.5, ReviewCount: atoms.IntPtr(12), OnRate: &act, Layout: layout},
		Price:             &atoms.PriceAtom{ID: "pr", AmountText: "$9", Emphasized: atoms.BoolPtr(true), Layout: layout},
		Badge:             &atoms.BadgeAtom{ID: "bg", Count: atoms.IntPtr(3), Layout: layout, Motion: motion},
		AlertBanner:       &atoms.AlertBannerAtom{ID: "al", Title: "Notice", Icon: txt.PrefixIcon, OnAction: &act, OnDismiss: &act, Layout: layout},
		StatTile:          &atoms.StatTileAtom{ID: "st", Label: "ARR", Value: "$1M", DeltaPositive: atoms.BoolPtr(true), Icon: txt.PrefixIcon, OnClick: &act, Layout: layout},
		KeyValueRow:       &atoms.KeyValueRowAtom{ID: "kv", Label: "Total", Value: "$10", ValueColor: txt.Color, OnClick: &act, Layout: layout},
		QrCode:            &atoms.QrCodeAtom{ID: "qr", Payload: "pay://1", OnClick: &act, Layout: layout},
		TextField:         &atoms.TextFieldAtom{FieldID: "tf", Label: "Name"},
		Switch:            &atoms.SwitchAtom{FieldID: "sw", Label: "On", Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		Checkbox:          &atoms.CheckboxAtom{FieldID: "cb", Label: "Agree", Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		Slider:            &atoms.SliderAtom{FieldID: "sl", Value: 5, ShowValue: atoms.BoolPtr(true), Enabled: atoms.BoolPtr(true), OnChange: &act, Layout: layout},
		MediaPager:        &mp,
		OnClick:           &act,
		Tracking:          tracking,
		ClickTracking:     tracking,
		Layout:            layout,
		Motion:            motion,
		Children: []snippets.ComposedNode{
			{NodeID: "child_1", Kind: snippets.ComposedNodeText, Text: &txt},
		},
	}

	leafEnv := snippets.SnippetEnvelope{
		SnippetID:   "leaf_hdr",
		SnippetType: snippets.SnippetTypeHeader,
		Data: snippets.HeaderSnippetData{
			Title:          txt,
			Subtitle:       &txt,
			LeadingIcon:    txt.PrefixIcon,
			Avatar:         &av,
			TrailingTag:    &tag,
			TrailingAction: &btn,
			Layout:         layout,
		},
		Tracking: tracking,
		Motion:   motion,
	}

	bannerData := snippets.BannerSnippetData{Title: txt, Body: &txt, Icon: txt.PrefixIcon, Image: &img, Tag: &tag, CTA: &btn, OnClick: &act, Layout: layout}
	metricData := snippets.MetricCardSnippetData{Label: txt, Value: txt, Delta: &tag, Icon: txt.PrefixIcon, Progress: allAtomsNode.Progress, OnClick: &act, Layout: layout}
	cardData := snippets.CardSnippetData{Title: txt, Subtitle: &txt, Description: &txt, Media: &img, Avatar: &av, Skeletons: []atoms.SkeletonAtom{{Kind: atoms.SkeletonText, WidthDp: atoms.IntPtr(40), HeightDp: atoms.IntPtr(12), Layout: layout}}, Badge: &tag, PrimaryButton: &btn, SecondaryButton: &btn, OnClick: &act, Layout: layout}
	actionRowData := snippets.ActionRowSnippetData{Title: txt, Subtitle: &txt, LeadingIcon: txt.PrefixIcon, TrailingTag: &tag, TrailingIcon: txt.SuffixIcon, OnClick: &act, Layout: layout}
	formData := snippets.FormSnippetData{FormID: "f1", Title: &txt, Description: &txt, Fields: []atoms.TextFieldAtom{{FieldID: "name", Label: "Name"}}, Switches: []atoms.SwitchAtom{*allAtomsNode.Switch}, Checkboxes: []atoms.CheckboxAtom{*allAtomsNode.Checkbox}, Sliders: []atoms.SliderAtom{*allAtomsNode.Slider}, SubmitButton: btn, CancelButton: &btn, Layout: layout}
	emptyData := snippets.EmptyStateSnippetData{Title: txt, Message: &txt, Icon: txt.PrefixIcon, Image: &img, ActionButton: &btn, Layout: layout}
	dividerData := snippets.DividerSnippetData{Divider: *allAtomsNode.Divider, Layout: layout}
	spacerData := snippets.SpacerSnippetData{Spacer: *allAtomsNode.Spacer}
	carouselData := snippets.CarouselSnippetData{Title: &txt, Items: []snippets.SnippetEnvelope{leafEnv}, ItemWidthDp: atoms.IntPtr(200), ItemWidthByWidth: &snippets.ResponsiveIntSpec{Compact: atoms.IntPtr(180), Medium: atoms.IntPtr(220), Expanded: atoms.IntPtr(260)}, SpacingDp: atoms.IntPtr(8), Layout: layout}
	gridData := snippets.GridSnippetData{Title: &txt, Columns: 2, ColumnsByWidth: allAtomsNode.ColumnsByWidth, SpacingDp: atoms.IntPtr(8), Items: []snippets.SnippetEnvelope{leafEnv}, Layout: layout}
	tabsData := snippets.TabsSnippetData{Tabs: []snippets.TabItemSpec{{ID: "t0", Title: "Tab", Badge: &tag, Snippets: []snippets.SnippetEnvelope{leafEnv}}}, Layout: layout}
	accData := snippets.AccordionSnippetData{Title: txt, Subtitle: &txt, Snippets: []snippets.SnippetEnvelope{leafEnv}, Layout: layout}
	prodData := snippets.ProductCardSnippetData{ProductID: "p1", Title: txt, Subtitle: &txt, Price: txt, OriginalPrice: &txt, Badge: &tag, Image: &img, Stepper: stepper, Rating: &txt, OnClick: &act, Layout: layout}
	swipeData := snippets.SwipeDeckSnippetData{DeckID: "d1", Cards: []snippets.SwipeCardItem{{CardID: "c1", Title: txt, Subtitle: &txt, Bio: &txt, Badge: &tag, DistanceText: &txt, Image: &img, Tags: []atoms.TagAtom{tag}, OnLike: &act, OnNope: &act, OnSuperLike: &act, OnClick: &act}}, EmptyTitle: &txt, EmptyMessage: &txt, OnLike: &act, OnNope: &act, OnSuperLike: &act, OnUndo: &act, Layout: layout}
	searchData := snippets.SearchBarSnippetData{SearchID: "sb1", LeadingIcon: txt.PrefixIcon, TrailingIcon: txt.SuffixIcon, OnSubmit: &act, OnClear: &act, OnTrailingClick: &act, Layout: layout}
	chipGroupData := snippets.ChipGroupSnippetData{GroupID: "cg1", Title: &txt, Chips: []snippets.FilterChipItem{{ID: "c1", Label: "All", Icon: txt.PrefixIcon, OnClick: &act}}, Layout: layout}
	nudgeData := snippets.NudgeBarSnippetData{NudgeID: "n1", Title: txt, Subtitle: &txt, Icon: txt.PrefixIcon, Badge: &tag, Countdown: &cd, Progress: atoms.Float64Ptr(0.6), CTA: &btn, OnDismiss: &act, OnClick: &act, Layout: layout}
	marqueeData := snippets.MarqueeStripSnippetData{StripID: "m1", Items: []snippets.MarqueeItem{{ID: "i1", Text: "Deal", Icon: txt.PrefixIcon, Badge: &tag, OnClick: &act}}, Layout: layout}
	trackerData := snippets.OrderTrackerSnippetData{TrackerID: "ot1", OrderCode: "#1", Headline: txt, EtaCountdown: &cd, EtaBadge: &tag, Steps: []snippets.OrderTrackerStep{{ID: "s1", Label: "Packed", Icon: txt.PrefixIcon}}, PrimaryAction: &btn, SecondaryAction: &btn, Layout: layout}
	composedData := snippets.ComposedBlockSnippetData{BlockID: "cb1", Root: allAtomsNode, Layout: layout}
	customSlotData := snippets.CustomSlotSnippetData{
		SlotID:       "cs1",
		SlotType:     "map",
		MinHeightDp:  atoms.IntPtr(200),
		AspectRatio:  atoms.Float64Ptr(1.5),
		InitialState: map[string]any{"nested": map[string]any{"arr": []any{"x", []string{"s"}, []byte("raw")}}},
		OnEvent:      map[string]actions.ActionTrigger{"tap": act},
		Fallback:     &leafEnv,
		Layout:       layout,
	}
	graphData := snippets.GraphCanvasSnippetData{
		CanvasID:      "gc1",
		Title:         &txt,
		Subtitle:      &txt,
		Nodes:         []snippets.GraphNodeSpec{{NodeID: "n1", Label: "N1", BgColor: txt.Color, BorderColor: txt.Color, Draggable: atoms.BoolPtr(true), OnClick: &act, OnDragEnd: &act, Tracking: tracking}},
		Edges:         []snippets.GraphEdgeSpec{{EdgeID: "e1", FromNodeID: "n1", ToNodeID: "n1", Color: txt.Color, OnClick: &act}},
		AllowPan:      atoms.BoolPtr(true),
		AllowZoom:     atoms.BoolPtr(true),
		AllowNodeDrag: atoms.BoolPtr(true),
		OnNodeMoved:   &act,
		OnCanvasTap:   &act,
		Layout:        layout,
	}

	orig := snippets.PageResponse{
		PageID: "full-clone",
		Title:  "Full Clone",
		Toolbar: &snippets.ToolbarSpec{
			Title:           &txt,
			Subtitle:        &txt,
			NavigationIcon:  txt.PrefixIcon,
			TrailingActions: []atoms.IconAtom{*txt.PrefixIcon},
			BgColor:         txt.Color,
		},
		BottomBar: &snippets.BottomBarSpec{
			PrimaryButton:   &btn,
			SecondaryButton: &btn,
			HelperText:      &txt,
			Layout:          layout,
			Motion:          motion,
		},
		FloatingCart: &snippets.FloatingCartSpec{
			Label:                      "Cart",
			EtaBadge:                   &tag,
			CTA:                        btn,
			Motion:                     motion,
			FreeDeliveryThresholdCents: atoms.IntPtr(2500),
		},
		PageActions:   []actions.ActionTrigger{act},
		Pagination:    &snippets.PaginationSpec{NextCursor: "c2", HasMore: true, LoadMoreAction: &act},
		PullToRefresh: &act,
		AdaptiveLayout: &snippets.AdaptivePageSpec{
			LayoutMode:          snippets.LayoutModeSplitPane,
			MaxWidthDp:          atoms.IntPtr(1200),
			SplitPaneEnabled:    true,
			SecondarySnippetIDs: []string{"s1"},
		},
		Tracking: tracking,
		StreamSpec: &snippets.SseStreamSpec{
			Path:        "/api/v1/streams/ai-assistant",
			AutoConnect: true,
			Headers:     map[string]string{"X-Test": "1"},
			RetryMs:     snippets.Int64Ptr(2000),
		},
		Snippets: []snippets.SnippetEnvelope{
			leafEnv,
			{SnippetID: "p_hdr", Data: &snippets.HeaderSnippetData{Title: txt}},
			{SnippetID: "s_ban", Data: bannerData},
			{SnippetID: "p_ban", Data: &bannerData},
			{SnippetID: "s_met", Data: metricData},
			{SnippetID: "p_met", Data: &metricData},
			{SnippetID: "s_crd", Data: cardData},
			{SnippetID: "p_crd", Data: &cardData},
			{SnippetID: "s_arw", Data: actionRowData},
			{SnippetID: "p_arw", Data: &actionRowData},
			{SnippetID: "s_frm", Data: formData},
			{SnippetID: "p_frm", Data: &formData},
			{SnippetID: "s_emp", Data: emptyData},
			{SnippetID: "p_emp", Data: &emptyData},
			{SnippetID: "s_div", Data: dividerData},
			{SnippetID: "p_div", Data: &dividerData},
			{SnippetID: "s_spc", Data: spacerData},
			{SnippetID: "p_spc", Data: &spacerData},
			{SnippetID: "s_car", Data: carouselData},
			{SnippetID: "p_car", Data: &carouselData},
			{SnippetID: "s_grd", Data: gridData},
			{SnippetID: "p_grd", Data: &gridData},
			{SnippetID: "s_tab", Data: tabsData},
			{SnippetID: "p_tab", Data: &tabsData},
			{SnippetID: "s_acc", Data: accData},
			{SnippetID: "p_acc", Data: &accData},
			{SnippetID: "s_prd", Data: prodData},
			{SnippetID: "p_prd", Data: &prodData},
			{SnippetID: "s_swp", Data: swipeData},
			{SnippetID: "p_swp", Data: &swipeData},
			{SnippetID: "s_src", Data: searchData},
			{SnippetID: "p_src", Data: &searchData},
			{SnippetID: "s_chg", Data: chipGroupData},
			{SnippetID: "p_chg", Data: &chipGroupData},
			{SnippetID: "s_ndg", Data: nudgeData},
			{SnippetID: "p_ndg", Data: &nudgeData},
			{SnippetID: "s_mrq", Data: marqueeData},
			{SnippetID: "p_mrq", Data: &marqueeData},
			{SnippetID: "s_trk", Data: trackerData},
			{SnippetID: "p_trk", Data: &trackerData},
			{SnippetID: "s_cmp", Data: composedData},
			{SnippetID: "p_cmp", Data: &composedData},
			{SnippetID: "s_csl", Data: customSlotData},
			{SnippetID: "p_csl", Data: &customSlotData},
			{SnippetID: "s_grp", Data: graphData},
			{SnippetID: "p_grp", Data: &graphData},
			{SnippetID: "s_map", Data: map[string]any{"k": []any{map[string]string{"a": "b"}, leafEnv, &leafEnv, []snippets.SnippetEnvelope{leafEnv}, allAtomsNode, &allAtomsNode, act, &act}}},
			{SnippetID: "s_nil", Data: nil},
		},
	}

	cloned := snippets.ClonePage(orig)
	if !reflect.DeepEqual(cloned, orig) {
		t.Fatal("cloned page does not deep-equal original")
	}

	// Mutate nested state in cloned and confirm orig stays completely unchanged.
	cloned.Toolbar.Title.Text = "changed"
	cloned.StreamSpec.Headers["X-Test"] = "999"
	cloned.Tracking.Properties["k"] = "mutated"
	cloned.AdaptiveLayout.SecondarySnippetIDs[0] = "changed"
	cloned.PageActions[0].Tracking.Properties["src"] = "changed"
	cloned.Snippets[len(cloned.Snippets)-2].Data.(map[string]any)["k"].([]any)[0].(map[string]string)["a"] = "mut"
	if orig.Toolbar.Title.Text != "Hello" ||
		orig.StreamSpec.Headers["X-Test"] != "1" ||
		orig.Tracking.Properties["k"] != "v" ||
		orig.AdaptiveLayout.SecondarySnippetIDs[0] != "s1" ||
		orig.PageActions[0].Tracking.Properties["src"] != "orig" ||
		orig.Snippets[len(orig.Snippets)-2].Data.(map[string]any)["k"].([]any)[0].(map[string]string)["a"] != "b" {
		t.Fatal("mutating cloned page leaked into original")
	}
}
