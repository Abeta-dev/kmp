package snippets

import (
	"slices"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/actions"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/atoms"
)

// ClonePage returns a deep copy of page with all nested slices, maps, pointer structs,
// snippet data payloads, and action triggers isolated from the original.
// It uses explicit typed cloning with zero reflection so it can never panic on arbitrary data.
func ClonePage(page PageResponse) PageResponse {
	if page.Toolbar != nil {
		tb := *page.Toolbar
		tb.Title = cloneTextAtomPtr(tb.Title)
		tb.Subtitle = cloneTextAtomPtr(tb.Subtitle)
		tb.NavigationIcon = cloneIconAtomPtr(tb.NavigationIcon)
		if tb.TrailingActions != nil {
			trailing := make([]atoms.IconAtom, len(tb.TrailingActions))
			for i, ic := range tb.TrailingActions {
				trailing[i] = cloneIconAtom(ic)
			}
			tb.TrailingActions = trailing
		}
		tb.BgColor = cloneColorRefPtr(tb.BgColor)
		page.Toolbar = &tb
	}

	page.Snippets = cloneSnippetEnvelopes(page.Snippets)

	if page.BottomBar != nil {
		bb := *page.BottomBar
		bb.PrimaryButton = cloneButtonAtomPtr(bb.PrimaryButton)
		bb.SecondaryButton = cloneButtonAtomPtr(bb.SecondaryButton)
		bb.HelperText = cloneTextAtomPtr(bb.HelperText)
		bb.Layout = cloneLayoutConfigPtr(bb.Layout)
		bb.Motion = cloneMotionSpecPtr(bb.Motion)
		page.BottomBar = &bb
	}

	if page.FloatingCart != nil {
		fc := *page.FloatingCart
		fc.EtaBadge = cloneTagAtomPtr(fc.EtaBadge)
		fc.CTA = cloneButtonAtom(fc.CTA)
		fc.Motion = cloneMotionSpecPtr(fc.Motion)
		fc.FreeDeliveryThresholdCents = clonePtr(fc.FreeDeliveryThresholdCents)
		page.FloatingCart = &fc
	}

	if page.PageActions != nil {
		acts := make([]actions.ActionTrigger, len(page.PageActions))
		for i, a := range page.PageActions {
			acts[i] = cloneActionTrigger(a)
		}
		page.PageActions = acts
	}

	if page.Pagination != nil {
		pg := *page.Pagination
		pg.LoadMoreAction = cloneActionTriggerPtr(pg.LoadMoreAction)
		page.Pagination = &pg
	}

	page.PullToRefresh = cloneActionTriggerPtr(page.PullToRefresh)

	if page.AdaptiveLayout != nil {
		al := *page.AdaptiveLayout
		al.MaxWidthDp = clonePtr(al.MaxWidthDp)
		if al.SecondarySnippetIDs != nil {
			al.SecondarySnippetIDs = slices.Clone(al.SecondarySnippetIDs)
		}
		page.AdaptiveLayout = &al
	}

	page.Tracking = cloneTrackingMetaPtr(page.Tracking)

	if page.StreamSpec != nil {
		ss := *page.StreamSpec
		ss.Headers = cloneStringMap(ss.Headers)
		ss.RetryMs = clonePtr(ss.RetryMs)
		page.StreamSpec = &ss
	}

	return page
}

func cloneSnippetEnvelopes(envs []SnippetEnvelope) []SnippetEnvelope {
	if envs == nil {
		return nil
	}
	out := make([]SnippetEnvelope, len(envs))
	for i, env := range envs {
		out[i] = cloneSnippetEnvelope(env)
	}
	return out
}

func cloneSnippetEnvelope(env SnippetEnvelope) SnippetEnvelope {
	env.Data = cloneSnippetData(env.Data)
	env.Tracking = cloneTrackingMetaPtr(env.Tracking)
	env.Motion = cloneMotionSpecPtr(env.Motion)
	return env
}

func cloneResponsiveColumnsPtr(p *ResponsiveColumnsSpec) *ResponsiveColumnsSpec {
	if p == nil {
		return nil
	}
	return &ResponsiveColumnsSpec{
		Compact:  clonePtr(p.Compact),
		Medium:   clonePtr(p.Medium),
		Expanded: clonePtr(p.Expanded),
	}
}

func cloneResponsiveIntPtr(p *ResponsiveIntSpec) *ResponsiveIntSpec {
	if p == nil {
		return nil
	}
	return &ResponsiveIntSpec{
		Compact:  clonePtr(p.Compact),
		Medium:   clonePtr(p.Medium),
		Expanded: clonePtr(p.Expanded),
	}
}

func cloneSnippetData(data any) any {
	switch d := data.(type) {
	case nil:
		return nil
	case HeaderSnippetData:
		return cloneHeaderData(d)
	case *HeaderSnippetData:
		if d == nil {
			return (*HeaderSnippetData)(nil)
		}
		cp := cloneHeaderData(*d)
		return &cp
	case BannerSnippetData:
		return cloneBannerData(d)
	case *BannerSnippetData:
		if d == nil {
			return (*BannerSnippetData)(nil)
		}
		cp := cloneBannerData(*d)
		return &cp
	case MetricCardSnippetData:
		return cloneMetricCardData(d)
	case *MetricCardSnippetData:
		if d == nil {
			return (*MetricCardSnippetData)(nil)
		}
		cp := cloneMetricCardData(*d)
		return &cp
	case CardSnippetData:
		return cloneCardData(d)
	case *CardSnippetData:
		if d == nil {
			return (*CardSnippetData)(nil)
		}
		cp := cloneCardData(*d)
		return &cp
	case ActionRowSnippetData:
		return cloneActionRowData(d)
	case *ActionRowSnippetData:
		if d == nil {
			return (*ActionRowSnippetData)(nil)
		}
		cp := cloneActionRowData(*d)
		return &cp
	case FormSnippetData:
		return cloneFormData(d)
	case *FormSnippetData:
		if d == nil {
			return (*FormSnippetData)(nil)
		}
		cp := cloneFormData(*d)
		return &cp
	case EmptyStateSnippetData:
		return cloneEmptyStateData(d)
	case *EmptyStateSnippetData:
		if d == nil {
			return (*EmptyStateSnippetData)(nil)
		}
		cp := cloneEmptyStateData(*d)
		return &cp
	case DividerSnippetData:
		return cloneDividerData(d)
	case *DividerSnippetData:
		if d == nil {
			return (*DividerSnippetData)(nil)
		}
		cp := cloneDividerData(*d)
		return &cp
	case SpacerSnippetData:
		return SpacerSnippetData{Spacer: cloneSpacerAtom(d.Spacer)}
	case *SpacerSnippetData:
		if d == nil {
			return (*SpacerSnippetData)(nil)
		}
		cp := SpacerSnippetData{Spacer: cloneSpacerAtom(d.Spacer)}
		return &cp
	case CarouselSnippetData:
		return cloneCarouselData(d)
	case *CarouselSnippetData:
		if d == nil {
			return (*CarouselSnippetData)(nil)
		}
		cp := cloneCarouselData(*d)
		return &cp
	case GridSnippetData:
		return cloneGridData(d)
	case *GridSnippetData:
		if d == nil {
			return (*GridSnippetData)(nil)
		}
		cp := cloneGridData(*d)
		return &cp
	case TabsSnippetData:
		return cloneTabsData(d)
	case *TabsSnippetData:
		if d == nil {
			return (*TabsSnippetData)(nil)
		}
		cp := cloneTabsData(*d)
		return &cp
	case AccordionSnippetData:
		return cloneAccordionData(d)
	case *AccordionSnippetData:
		if d == nil {
			return (*AccordionSnippetData)(nil)
		}
		cp := cloneAccordionData(*d)
		return &cp
	case ProductCardSnippetData:
		return cloneProductCardData(d)
	case *ProductCardSnippetData:
		if d == nil {
			return (*ProductCardSnippetData)(nil)
		}
		cp := cloneProductCardData(*d)
		return &cp
	case SwipeDeckSnippetData:
		return cloneSwipeDeckData(d)
	case *SwipeDeckSnippetData:
		if d == nil {
			return (*SwipeDeckSnippetData)(nil)
		}
		cp := cloneSwipeDeckData(*d)
		return &cp
	case SearchBarSnippetData:
		return cloneSearchBarData(d)
	case *SearchBarSnippetData:
		if d == nil {
			return (*SearchBarSnippetData)(nil)
		}
		cp := cloneSearchBarData(*d)
		return &cp
	case ChipGroupSnippetData:
		return cloneChipGroupData(d)
	case *ChipGroupSnippetData:
		if d == nil {
			return (*ChipGroupSnippetData)(nil)
		}
		cp := cloneChipGroupData(*d)
		return &cp
	case NudgeBarSnippetData:
		return cloneNudgeBarData(d)
	case *NudgeBarSnippetData:
		if d == nil {
			return (*NudgeBarSnippetData)(nil)
		}
		cp := cloneNudgeBarData(*d)
		return &cp
	case MarqueeStripSnippetData:
		return cloneMarqueeStripData(d)
	case *MarqueeStripSnippetData:
		if d == nil {
			return (*MarqueeStripSnippetData)(nil)
		}
		cp := cloneMarqueeStripData(*d)
		return &cp
	case OrderTrackerSnippetData:
		return cloneOrderTrackerData(d)
	case *OrderTrackerSnippetData:
		if d == nil {
			return (*OrderTrackerSnippetData)(nil)
		}
		cp := cloneOrderTrackerData(*d)
		return &cp
	case ComposedBlockSnippetData:
		return cloneComposedBlockData(d)
	case *ComposedBlockSnippetData:
		if d == nil {
			return (*ComposedBlockSnippetData)(nil)
		}
		cp := cloneComposedBlockData(*d)
		return &cp
	case CustomSlotSnippetData:
		return cloneCustomSlotData(d)
	case *CustomSlotSnippetData:
		if d == nil {
			return (*CustomSlotSnippetData)(nil)
		}
		cp := cloneCustomSlotData(*d)
		return &cp
	case GraphCanvasSnippetData:
		return cloneGraphCanvasData(d)
	case *GraphCanvasSnippetData:
		if d == nil {
			return (*GraphCanvasSnippetData)(nil)
		}
		cp := cloneGraphCanvasData(*d)
		return &cp
	default:
		return cloneAnyValue(data)
	}
}

func cloneHeaderData(d HeaderSnippetData) HeaderSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.LeadingIcon = cloneIconAtomPtr(d.LeadingIcon)
	d.Avatar = cloneAvatarAtomPtr(d.Avatar)
	d.TrailingTag = cloneTagAtomPtr(d.TrailingTag)
	d.TrailingAction = cloneButtonAtomPtr(d.TrailingAction)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneBannerData(d BannerSnippetData) BannerSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Body = cloneTextAtomPtr(d.Body)
	d.Icon = cloneIconAtomPtr(d.Icon)
	d.Image = cloneImageAtomPtr(d.Image)
	d.Tag = cloneTagAtomPtr(d.Tag)
	d.CTA = cloneButtonAtomPtr(d.CTA)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneMetricCardData(d MetricCardSnippetData) MetricCardSnippetData {
	d.Label = cloneTextAtom(d.Label)
	d.Value = cloneTextAtom(d.Value)
	d.Delta = cloneTagAtomPtr(d.Delta)
	d.Icon = cloneIconAtomPtr(d.Icon)
	d.Progress = cloneProgressAtomPtr(d.Progress)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneCardData(d CardSnippetData) CardSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.Description = cloneTextAtomPtr(d.Description)
	d.Media = cloneImageAtomPtr(d.Media)
	d.Avatar = cloneAvatarAtomPtr(d.Avatar)
	if d.Skeletons != nil {
		sk := make([]atoms.SkeletonAtom, len(d.Skeletons))
		for i, item := range d.Skeletons {
			sk[i] = cloneSkeletonAtom(item)
		}
		d.Skeletons = sk
	}
	d.Badge = cloneTagAtomPtr(d.Badge)
	d.PrimaryButton = cloneButtonAtomPtr(d.PrimaryButton)
	d.SecondaryButton = cloneButtonAtomPtr(d.SecondaryButton)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneActionRowData(d ActionRowSnippetData) ActionRowSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.LeadingIcon = cloneIconAtomPtr(d.LeadingIcon)
	d.TrailingTag = cloneTagAtomPtr(d.TrailingTag)
	d.TrailingIcon = cloneIconAtomPtr(d.TrailingIcon)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneFormData(d FormSnippetData) FormSnippetData {
	d.Title = cloneTextAtomPtr(d.Title)
	d.Description = cloneTextAtomPtr(d.Description)
	if d.Fields != nil {
		d.Fields = slices.Clone(d.Fields)
	}
	if d.Switches != nil {
		sw := make([]atoms.SwitchAtom, len(d.Switches))
		for i, item := range d.Switches {
			sw[i] = cloneSwitchAtom(item)
		}
		d.Switches = sw
	}
	if d.Checkboxes != nil {
		cb := make([]atoms.CheckboxAtom, len(d.Checkboxes))
		for i, item := range d.Checkboxes {
			cb[i] = cloneCheckboxAtom(item)
		}
		d.Checkboxes = cb
	}
	if d.Sliders != nil {
		sl := make([]atoms.SliderAtom, len(d.Sliders))
		for i, item := range d.Sliders {
			sl[i] = cloneSliderAtom(item)
		}
		d.Sliders = sl
	}
	d.SubmitButton = cloneButtonAtom(d.SubmitButton)
	d.CancelButton = cloneButtonAtomPtr(d.CancelButton)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneEmptyStateData(d EmptyStateSnippetData) EmptyStateSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Message = cloneTextAtomPtr(d.Message)
	d.Icon = cloneIconAtomPtr(d.Icon)
	d.Image = cloneImageAtomPtr(d.Image)
	d.ActionButton = cloneButtonAtomPtr(d.ActionButton)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneDividerData(d DividerSnippetData) DividerSnippetData {
	d.Divider = cloneDividerAtom(d.Divider)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneCarouselData(d CarouselSnippetData) CarouselSnippetData {
	d.Title = cloneTextAtomPtr(d.Title)
	d.Items = cloneSnippetEnvelopes(d.Items)
	d.ItemWidthDp = clonePtr(d.ItemWidthDp)
	d.ItemWidthByWidth = cloneResponsiveIntPtr(d.ItemWidthByWidth)
	d.SpacingDp = clonePtr(d.SpacingDp)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneGridData(d GridSnippetData) GridSnippetData {
	d.Title = cloneTextAtomPtr(d.Title)
	d.ColumnsByWidth = cloneResponsiveColumnsPtr(d.ColumnsByWidth)
	d.SpacingDp = clonePtr(d.SpacingDp)
	d.Items = cloneSnippetEnvelopes(d.Items)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneTabsData(d TabsSnippetData) TabsSnippetData {
	if d.Tabs != nil {
		tabs := make([]TabItemSpec, len(d.Tabs))
		for i, tab := range d.Tabs {
			tab.Badge = cloneTagAtomPtr(tab.Badge)
			tab.Snippets = cloneSnippetEnvelopes(tab.Snippets)
			tabs[i] = tab
		}
		d.Tabs = tabs
	}
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneAccordionData(d AccordionSnippetData) AccordionSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.Snippets = cloneSnippetEnvelopes(d.Snippets)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneProductCardData(d ProductCardSnippetData) ProductCardSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.Price = cloneTextAtom(d.Price)
	d.OriginalPrice = cloneTextAtomPtr(d.OriginalPrice)
	d.Badge = cloneTagAtomPtr(d.Badge)
	d.Image = cloneImageAtomPtr(d.Image)
	d.Stepper = cloneStepperAtom(d.Stepper)
	d.Rating = cloneTextAtomPtr(d.Rating)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneSwipeDeckData(d SwipeDeckSnippetData) SwipeDeckSnippetData {
	if d.Cards != nil {
		cards := make([]SwipeCardItem, len(d.Cards))
		for i, c := range d.Cards {
			c.Title = cloneTextAtom(c.Title)
			c.Subtitle = cloneTextAtomPtr(c.Subtitle)
			c.Bio = cloneTextAtomPtr(c.Bio)
			c.Badge = cloneTagAtomPtr(c.Badge)
			c.DistanceText = cloneTextAtomPtr(c.DistanceText)
			c.Image = cloneImageAtomPtr(c.Image)
			if c.Tags != nil {
				tags := make([]atoms.TagAtom, len(c.Tags))
				for j, tg := range c.Tags {
					tags[j] = cloneTagAtom(tg)
				}
				c.Tags = tags
			}
			c.OnLike = cloneActionTriggerPtr(c.OnLike)
			c.OnNope = cloneActionTriggerPtr(c.OnNope)
			c.OnSuperLike = cloneActionTriggerPtr(c.OnSuperLike)
			c.OnClick = cloneActionTriggerPtr(c.OnClick)
			cards[i] = c
		}
		d.Cards = cards
	}
	d.EmptyTitle = cloneTextAtomPtr(d.EmptyTitle)
	d.EmptyMessage = cloneTextAtomPtr(d.EmptyMessage)
	d.OnLike = cloneActionTriggerPtr(d.OnLike)
	d.OnNope = cloneActionTriggerPtr(d.OnNope)
	d.OnSuperLike = cloneActionTriggerPtr(d.OnSuperLike)
	d.OnUndo = cloneActionTriggerPtr(d.OnUndo)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneSearchBarData(d SearchBarSnippetData) SearchBarSnippetData {
	d.LeadingIcon = cloneIconAtomPtr(d.LeadingIcon)
	d.TrailingIcon = cloneIconAtomPtr(d.TrailingIcon)
	d.OnSubmit = cloneActionTriggerPtr(d.OnSubmit)
	d.OnClear = cloneActionTriggerPtr(d.OnClear)
	d.OnTrailingClick = cloneActionTriggerPtr(d.OnTrailingClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneChipGroupData(d ChipGroupSnippetData) ChipGroupSnippetData {
	d.Title = cloneTextAtomPtr(d.Title)
	if d.Chips != nil {
		chips := make([]FilterChipItem, len(d.Chips))
		for i, ch := range d.Chips {
			ch.Icon = cloneIconAtomPtr(ch.Icon)
			ch.OnClick = cloneActionTriggerPtr(ch.OnClick)
			chips[i] = ch
		}
		d.Chips = chips
	}
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneNudgeBarData(d NudgeBarSnippetData) NudgeBarSnippetData {
	d.Title = cloneTextAtom(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	d.Icon = cloneIconAtomPtr(d.Icon)
	d.Badge = cloneTagAtomPtr(d.Badge)
	d.Countdown = cloneCountdownAtomPtr(d.Countdown)
	d.Progress = clonePtr(d.Progress)
	d.CTA = cloneButtonAtomPtr(d.CTA)
	d.OnDismiss = cloneActionTriggerPtr(d.OnDismiss)
	d.OnClick = cloneActionTriggerPtr(d.OnClick)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneMarqueeStripData(d MarqueeStripSnippetData) MarqueeStripSnippetData {
	if d.Items != nil {
		items := make([]MarqueeItem, len(d.Items))
		for i, it := range d.Items {
			it.Icon = cloneIconAtomPtr(it.Icon)
			it.Badge = cloneTagAtomPtr(it.Badge)
			it.OnClick = cloneActionTriggerPtr(it.OnClick)
			items[i] = it
		}
		d.Items = items
	}
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneOrderTrackerData(d OrderTrackerSnippetData) OrderTrackerSnippetData {
	d.Headline = cloneTextAtom(d.Headline)
	d.EtaCountdown = cloneCountdownAtomPtr(d.EtaCountdown)
	d.EtaBadge = cloneTagAtomPtr(d.EtaBadge)
	if d.Steps != nil {
		steps := make([]OrderTrackerStep, len(d.Steps))
		for i, st := range d.Steps {
			st.Icon = cloneIconAtomPtr(st.Icon)
			steps[i] = st
		}
		d.Steps = steps
	}
	d.PrimaryAction = cloneButtonAtomPtr(d.PrimaryAction)
	d.SecondaryAction = cloneButtonAtomPtr(d.SecondaryAction)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneComposedBlockData(d ComposedBlockSnippetData) ComposedBlockSnippetData {
	d.Root = cloneComposedNodeDeep(d.Root)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneComposedNodeDeep(n ComposedNode) ComposedNode {
	n.SpacingDp = clonePtr(n.SpacingDp)
	n.Columns = clonePtr(n.Columns)
	n.ColumnsByWidth = cloneResponsiveColumnsPtr(n.ColumnsByWidth)
	n.Weight = clonePtr(n.Weight)
	if n.Children != nil {
		children := make([]ComposedNode, len(n.Children))
		for i, ch := range n.Children {
			children[i] = cloneComposedNodeDeep(ch)
		}
		n.Children = children
	}
	n.Text = cloneTextAtomPtr(n.Text)
	n.Button = cloneButtonAtomPtr(n.Button)
	n.Tag = cloneTagAtomPtr(n.Tag)
	n.Icon = cloneIconAtomPtr(n.Icon)
	n.Image = cloneImageAtomPtr(n.Image)
	n.Avatar = cloneAvatarAtomPtr(n.Avatar)
	n.Progress = cloneProgressAtomPtr(n.Progress)
	n.Divider = cloneDividerAtomPtr(n.Divider)
	n.Spacer = cloneSpacerAtomPtr(n.Spacer)
	n.Stepper = cloneStepperAtomPtr(n.Stepper)
	n.Countdown = cloneCountdownAtomPtr(n.Countdown)
	n.CounterTypography = cloneTypographyRefPtr(n.CounterTypography)
	n.CounterColor = cloneColorRefPtr(n.CounterColor)
	n.RadioGroup = cloneRadioGroupAtomPtr(n.RadioGroup)
	n.Select = cloneSelectAtomPtr(n.Select)
	n.OtpInput = cloneOtpInputAtomPtr(n.OtpInput)
	n.Chip = cloneChipAtomPtr(n.Chip)
	n.SegmentedControl = cloneSegmentedControlAtomPtr(n.SegmentedControl)
	n.Rating = cloneRatingAtomPtr(n.Rating)
	n.Price = clonePriceAtomPtr(n.Price)
	n.Badge = cloneBadgeAtomPtr(n.Badge)
	n.AlertBanner = cloneAlertBannerAtomPtr(n.AlertBanner)
	n.StatTile = cloneStatTileAtomPtr(n.StatTile)
	n.KeyValueRow = cloneKeyValueRowAtomPtr(n.KeyValueRow)
	n.QrCode = cloneQrCodeAtomPtr(n.QrCode)
	n.TextField = clonePtr(n.TextField)
	n.Switch = cloneSwitchAtomPtr(n.Switch)
	n.Checkbox = cloneCheckboxAtomPtr(n.Checkbox)
	n.Slider = cloneSliderAtomPtr(n.Slider)
	n.MediaPager = cloneMediaPagerAtomPtr(n.MediaPager)
	n.OnClick = cloneActionTriggerPtr(n.OnClick)
	n.Tracking = cloneTrackingMetaPtr(n.Tracking)
	n.ClickTracking = cloneTrackingMetaPtr(n.ClickTracking)
	n.Layout = cloneLayoutConfigPtr(n.Layout)
	n.Motion = cloneMotionSpecPtr(n.Motion)
	return n
}

func cloneCustomSlotData(d CustomSlotSnippetData) CustomSlotSnippetData {
	d.MinHeightDp = clonePtr(d.MinHeightDp)
	d.AspectRatio = clonePtr(d.AspectRatio)
	if d.InitialState != nil {
		state := make(map[string]any, len(d.InitialState))
		for k, v := range d.InitialState {
			state[k] = cloneAnyValue(v)
		}
		d.InitialState = state
	}
	if d.OnEvent != nil {
		events := make(map[string]actions.ActionTrigger, len(d.OnEvent))
		for k, act := range d.OnEvent {
			events[k] = cloneActionTrigger(act)
		}
		d.OnEvent = events
	}
	if d.Fallback != nil {
		fb := cloneSnippetEnvelope(*d.Fallback)
		d.Fallback = &fb
	}
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}

func cloneGraphCanvasData(d GraphCanvasSnippetData) GraphCanvasSnippetData {
	d.Title = cloneTextAtomPtr(d.Title)
	d.Subtitle = cloneTextAtomPtr(d.Subtitle)
	if d.Nodes != nil {
		nodes := make([]GraphNodeSpec, len(d.Nodes))
		for i, n := range d.Nodes {
			n.BgColor = cloneColorRefPtr(n.BgColor)
			n.BorderColor = cloneColorRefPtr(n.BorderColor)
			n.Draggable = clonePtr(n.Draggable)
			n.OnClick = cloneActionTriggerPtr(n.OnClick)
			n.OnDragEnd = cloneActionTriggerPtr(n.OnDragEnd)
			n.Tracking = cloneTrackingMetaPtr(n.Tracking)
			nodes[i] = n
		}
		d.Nodes = nodes
	}
	if d.Edges != nil {
		edges := make([]GraphEdgeSpec, len(d.Edges))
		for i, e := range d.Edges {
			e.Color = cloneColorRefPtr(e.Color)
			e.OnClick = cloneActionTriggerPtr(e.OnClick)
			edges[i] = e
		}
		d.Edges = edges
	}
	d.AllowPan = clonePtr(d.AllowPan)
	d.AllowZoom = clonePtr(d.AllowZoom)
	d.AllowNodeDrag = clonePtr(d.AllowNodeDrag)
	d.OnNodeMoved = cloneActionTriggerPtr(d.OnNodeMoved)
	d.OnCanvasTap = cloneActionTriggerPtr(d.OnCanvasTap)
	d.Layout = cloneLayoutConfigPtr(d.Layout)
	return d
}
