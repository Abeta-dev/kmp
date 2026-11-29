package snippets

import (
	"bytes"
	"maps"
	"slices"

	"github.com/abeta-dev/kmp/bff/pkg/sdui/actions"
	"github.com/abeta-dev/kmp/bff/pkg/sdui/atoms"
)

func clonePtr[T any](p *T) *T {
	if p == nil {
		return nil
	}
	v := *p
	return &v
}

func cloneStringMap(m map[string]string) map[string]string {
	if m == nil {
		return nil
	}
	return maps.Clone(m)
}

func cloneAnyValue(v any) any {
	switch typed := v.(type) {
	case nil:
		return nil
	case map[string]any:
		out := make(map[string]any, len(typed))
		for k, item := range typed {
			out[k] = cloneAnyValue(item)
		}
		return out
	case []any:
		out := make([]any, len(typed))
		for i, item := range typed {
			out[i] = cloneAnyValue(item)
		}
		return out
	case map[string]string:
		return maps.Clone(typed)
	case []string:
		return slices.Clone(typed)
	case []byte:
		return bytes.Clone(typed)
	case SnippetEnvelope:
		return cloneSnippetEnvelope(typed)
	case *SnippetEnvelope:
		if typed == nil {
			return (*SnippetEnvelope)(nil)
		}
		cp := cloneSnippetEnvelope(*typed)
		return &cp
	case []SnippetEnvelope:
		return cloneSnippetEnvelopes(typed)
	case ComposedNode:
		return cloneComposedNodeDeep(typed)
	case *ComposedNode:
		if typed == nil {
			return (*ComposedNode)(nil)
		}
		cp := cloneComposedNodeDeep(*typed)
		return &cp
	case actions.ActionTrigger:
		return cloneActionTrigger(typed)
	case *actions.ActionTrigger:
		return cloneActionTriggerPtr(typed)
	default:
		return v
	}
}

func cloneActionTrigger(t actions.ActionTrigger) actions.ActionTrigger {
	if t.Payload != nil {
		t.Payload = bytes.Clone(t.Payload)
	}
	if t.Validations != nil {
		t.Validations = slices.Clone(t.Validations)
	}
	if t.SecondaryActions != nil {
		sec := make([]actions.ActionTrigger, len(t.SecondaryActions))
		for i, a := range t.SecondaryActions {
			sec[i] = cloneActionTrigger(a)
		}
		t.SecondaryActions = sec
	}
	if t.Tracking != nil {
		tr := *t.Tracking
		tr.Properties = cloneStringMap(tr.Properties)
		t.Tracking = &tr
	}
	return t
}

func cloneActionTriggerPtr(p *actions.ActionTrigger) *actions.ActionTrigger {
	if p == nil {
		return nil
	}
	cp := cloneActionTrigger(*p)
	return &cp
}

func cloneColorRefPtr(p *atoms.ColorTokenRef) *atoms.ColorTokenRef {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Alpha = clonePtr(p.Alpha)
	return &cp
}

func cloneTypographyRefPtr(p *atoms.TypographyTokenRef) *atoms.TypographyTokenRef {
	if p == nil {
		return nil
	}
	cp := *p
	cp.LetterSpacing = clonePtr(p.LetterSpacing)
	return &cp
}

func cloneCornerRadiusPtr(p *atoms.CornerRadiusSpec) *atoms.CornerRadiusSpec {
	if p == nil {
		return nil
	}
	return &atoms.CornerRadiusSpec{
		All:         clonePtr(p.All),
		TopStart:    clonePtr(p.TopStart),
		TopEnd:      clonePtr(p.TopEnd),
		BottomStart: clonePtr(p.BottomStart),
		BottomEnd:   clonePtr(p.BottomEnd),
	}
}

func cloneBorderPtr(p *atoms.BorderSpec) *atoms.BorderSpec {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Color.Alpha = clonePtr(p.Color.Alpha)
	return &cp
}

func cloneLayoutConfigPtr(p *atoms.LayoutConfig) *atoms.LayoutConfig {
	if p == nil {
		return nil
	}
	return &atoms.LayoutConfig{
		Padding:      clonePtr(p.Padding),
		Margin:       clonePtr(p.Margin),
		BgColor:      cloneColorRefPtr(p.BgColor),
		CornerRadius: cloneCornerRadiusPtr(p.CornerRadius),
		Border:       cloneBorderPtr(p.Border),
		FillMaxWidth: clonePtr(p.FillMaxWidth),
	}
}

func cloneTrackingMetaPtr(p *atoms.TrackingMeta) *atoms.TrackingMeta {
	if p == nil {
		return nil
	}
	return &atoms.TrackingMeta{
		EventName:  p.EventName,
		Properties: cloneStringMap(p.Properties),
	}
}

func cloneMotionSpecPtr(p *atoms.MotionSpec) *atoms.MotionSpec {
	if p == nil {
		return nil
	}
	cp := *p
	cp.DurationMs = clonePtr(p.DurationMs)
	return &cp
}

func cloneIconAtom(ic atoms.IconAtom) atoms.IconAtom {
	ic.SizeDp = clonePtr(ic.SizeDp)
	ic.Color = cloneColorRefPtr(ic.Color)
	ic.OnClick = cloneActionTriggerPtr(ic.OnClick)
	return ic
}

func cloneIconAtomPtr(p *atoms.IconAtom) *atoms.IconAtom {
	if p == nil {
		return nil
	}
	cp := cloneIconAtom(*p)
	return &cp
}

func cloneTagAtom(t atoms.TagAtom) atoms.TagAtom {
	t.BgColor = cloneColorRefPtr(t.BgColor)
	t.Border = cloneBorderPtr(t.Border)
	t.Icon = cloneIconAtomPtr(t.Icon)
	t.Motion = cloneMotionSpecPtr(t.Motion)
	return t
}

func cloneTagAtomPtr(p *atoms.TagAtom) *atoms.TagAtom {
	if p == nil {
		return nil
	}
	cp := cloneTagAtom(*p)
	return &cp
}

func cloneTextAtom(t atoms.TextAtom) atoms.TextAtom {
	t.Color = cloneColorRefPtr(t.Color)
	t.Typography = cloneTypographyRefPtr(t.Typography)
	t.MaxLines = clonePtr(t.MaxLines)
	t.PrefixIcon = cloneIconAtomPtr(t.PrefixIcon)
	t.SuffixIcon = cloneIconAtomPtr(t.SuffixIcon)
	t.OnClick = cloneActionTriggerPtr(t.OnClick)
	t.Layout = cloneLayoutConfigPtr(t.Layout)
	return t
}

func cloneTextAtomPtr(p *atoms.TextAtom) *atoms.TextAtom {
	if p == nil {
		return nil
	}
	cp := cloneTextAtom(*p)
	return &cp
}

func cloneButtonAtom(b atoms.ButtonAtom) atoms.ButtonAtom {
	b.Enabled = clonePtr(b.Enabled)
	b.LeadingIcon = cloneIconAtomPtr(b.LeadingIcon)
	b.TrailingIcon = cloneIconAtomPtr(b.TrailingIcon)
	b.OnClick = cloneActionTriggerPtr(b.OnClick)
	b.Layout = cloneLayoutConfigPtr(b.Layout)
	b.Motion = cloneMotionSpecPtr(b.Motion)
	return b
}

func cloneButtonAtomPtr(p *atoms.ButtonAtom) *atoms.ButtonAtom {
	if p == nil {
		return nil
	}
	cp := cloneButtonAtom(*p)
	return &cp
}

func cloneImageAtom(img atoms.ImageAtom) atoms.ImageAtom {
	img.WidthDp = clonePtr(img.WidthDp)
	img.HeightDp = clonePtr(img.HeightDp)
	img.CornerRadius = cloneCornerRadiusPtr(img.CornerRadius)
	img.OnClick = cloneActionTriggerPtr(img.OnClick)
	return img
}

func cloneImageAtomPtr(p *atoms.ImageAtom) *atoms.ImageAtom {
	if p == nil {
		return nil
	}
	cp := cloneImageAtom(*p)
	return &cp
}

func cloneDividerAtom(d atoms.DividerAtom) atoms.DividerAtom {
	d.ThicknessDp = clonePtr(d.ThicknessDp)
	d.Color = cloneColorRefPtr(d.Color)
	d.InsetStartDp = clonePtr(d.InsetStartDp)
	return d
}

func cloneDividerAtomPtr(p *atoms.DividerAtom) *atoms.DividerAtom {
	if p == nil {
		return nil
	}
	cp := cloneDividerAtom(*p)
	return &cp
}

func cloneSpacerAtom(s atoms.SpacerAtom) atoms.SpacerAtom {
	s.WidthDp = clonePtr(s.WidthDp)
	s.HeightDp = clonePtr(s.HeightDp)
	return s
}

func cloneSpacerAtomPtr(p *atoms.SpacerAtom) *atoms.SpacerAtom {
	if p == nil {
		return nil
	}
	cp := cloneSpacerAtom(*p)
	return &cp
}

func cloneProgressAtom(pr atoms.ProgressAtom) atoms.ProgressAtom {
	pr.Progress = clonePtr(pr.Progress)
	pr.Color = cloneColorRefPtr(pr.Color)
	return pr
}

func cloneProgressAtomPtr(p *atoms.ProgressAtom) *atoms.ProgressAtom {
	if p == nil {
		return nil
	}
	cp := cloneProgressAtom(*p)
	return &cp
}

func cloneSwitchAtom(sw atoms.SwitchAtom) atoms.SwitchAtom {
	sw.Enabled = clonePtr(sw.Enabled)
	sw.OnChange = cloneActionTriggerPtr(sw.OnChange)
	sw.Layout = cloneLayoutConfigPtr(sw.Layout)
	return sw
}

func cloneSwitchAtomPtr(p *atoms.SwitchAtom) *atoms.SwitchAtom {
	if p == nil {
		return nil
	}
	cp := cloneSwitchAtom(*p)
	return &cp
}

func cloneCheckboxAtom(cb atoms.CheckboxAtom) atoms.CheckboxAtom {
	cb.Enabled = clonePtr(cb.Enabled)
	cb.OnChange = cloneActionTriggerPtr(cb.OnChange)
	cb.Layout = cloneLayoutConfigPtr(cb.Layout)
	return cb
}

func cloneCheckboxAtomPtr(p *atoms.CheckboxAtom) *atoms.CheckboxAtom {
	if p == nil {
		return nil
	}
	cp := cloneCheckboxAtom(*p)
	return &cp
}

func cloneSliderAtom(sl atoms.SliderAtom) atoms.SliderAtom {
	sl.ShowValue = clonePtr(sl.ShowValue)
	sl.Enabled = clonePtr(sl.Enabled)
	sl.OnChange = cloneActionTriggerPtr(sl.OnChange)
	sl.Layout = cloneLayoutConfigPtr(sl.Layout)
	return sl
}

func cloneSliderAtomPtr(p *atoms.SliderAtom) *atoms.SliderAtom {
	if p == nil {
		return nil
	}
	cp := cloneSliderAtom(*p)
	return &cp
}

func cloneAvatarAtom(av atoms.AvatarAtom) atoms.AvatarAtom {
	av.SizeDp = clonePtr(av.SizeDp)
	av.BgColor = cloneColorRefPtr(av.BgColor)
	av.TextColor = cloneColorRefPtr(av.TextColor)
	av.OnClick = cloneActionTriggerPtr(av.OnClick)
	av.Layout = cloneLayoutConfigPtr(av.Layout)
	return av
}

func cloneAvatarAtomPtr(p *atoms.AvatarAtom) *atoms.AvatarAtom {
	if p == nil {
		return nil
	}
	cp := cloneAvatarAtom(*p)
	return &cp
}

func cloneSkeletonAtom(sk atoms.SkeletonAtom) atoms.SkeletonAtom {
	sk.WidthDp = clonePtr(sk.WidthDp)
	sk.HeightDp = clonePtr(sk.HeightDp)
	sk.Layout = cloneLayoutConfigPtr(sk.Layout)
	return sk
}

func cloneStepperAtom(st atoms.StepperAtom) atoms.StepperAtom {
	st.Enabled = clonePtr(st.Enabled)
	st.OnIncrement = cloneActionTriggerPtr(st.OnIncrement)
	st.OnDecrement = cloneActionTriggerPtr(st.OnDecrement)
	st.Layout = cloneLayoutConfigPtr(st.Layout)
	return st
}

func cloneStepperAtomPtr(p *atoms.StepperAtom) *atoms.StepperAtom {
	if p == nil {
		return nil
	}
	cp := cloneStepperAtom(*p)
	return &cp
}

func cloneCountdownAtom(cd atoms.CountdownAtom) atoms.CountdownAtom {
	cd.OnExpire = cloneActionTriggerPtr(cd.OnExpire)
	cd.Motion = cloneMotionSpecPtr(cd.Motion)
	return cd
}

func cloneCountdownAtomPtr(p *atoms.CountdownAtom) *atoms.CountdownAtom {
	if p == nil {
		return nil
	}
	cp := cloneCountdownAtom(*p)
	return &cp
}

func cloneOptionItems(items []atoms.OptionItem) []atoms.OptionItem {
	if items == nil {
		return nil
	}
	out := make([]atoms.OptionItem, len(items))
	for i, it := range items {
		it.Enabled = clonePtr(it.Enabled)
		out[i] = it
	}
	return out
}

func cloneRadioGroupAtomPtr(p *atoms.RadioGroupAtom) *atoms.RadioGroupAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Options = cloneOptionItems(p.Options)
	cp.Enabled = clonePtr(p.Enabled)
	cp.OnChange = cloneActionTriggerPtr(p.OnChange)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneSelectAtomPtr(p *atoms.SelectAtom) *atoms.SelectAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Options = cloneOptionItems(p.Options)
	cp.Enabled = clonePtr(p.Enabled)
	cp.OnChange = cloneActionTriggerPtr(p.OnChange)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneOtpInputAtomPtr(p *atoms.OtpInputAtom) *atoms.OtpInputAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Enabled = clonePtr(p.Enabled)
	cp.OnComplete = cloneActionTriggerPtr(p.OnComplete)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneChipAtomPtr(p *atoms.ChipAtom) *atoms.ChipAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Enabled = clonePtr(p.Enabled)
	cp.LeadingIcon = cloneIconAtomPtr(p.LeadingIcon)
	cp.OnClick = cloneActionTriggerPtr(p.OnClick)
	cp.OnRemove = cloneActionTriggerPtr(p.OnRemove)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneSegmentedControlAtomPtr(p *atoms.SegmentedControlAtom) *atoms.SegmentedControlAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Options = cloneOptionItems(p.Options)
	cp.Enabled = clonePtr(p.Enabled)
	cp.OnChange = cloneActionTriggerPtr(p.OnChange)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneRatingAtomPtr(p *atoms.RatingAtom) *atoms.RatingAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.ReviewCount = clonePtr(p.ReviewCount)
	cp.OnRate = cloneActionTriggerPtr(p.OnRate)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func clonePriceAtomPtr(p *atoms.PriceAtom) *atoms.PriceAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Emphasized = clonePtr(p.Emphasized)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneBadgeAtomPtr(p *atoms.BadgeAtom) *atoms.BadgeAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Count = clonePtr(p.Count)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	cp.Motion = cloneMotionSpecPtr(p.Motion)
	return &cp
}

func cloneAlertBannerAtomPtr(p *atoms.AlertBannerAtom) *atoms.AlertBannerAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.Icon = cloneIconAtomPtr(p.Icon)
	cp.OnAction = cloneActionTriggerPtr(p.OnAction)
	cp.OnDismiss = cloneActionTriggerPtr(p.OnDismiss)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneStatTileAtomPtr(p *atoms.StatTileAtom) *atoms.StatTileAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.DeltaPositive = clonePtr(p.DeltaPositive)
	cp.Icon = cloneIconAtomPtr(p.Icon)
	cp.OnClick = cloneActionTriggerPtr(p.OnClick)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneKeyValueRowAtomPtr(p *atoms.KeyValueRowAtom) *atoms.KeyValueRowAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.ValueColor = cloneColorRefPtr(p.ValueColor)
	cp.OnClick = cloneActionTriggerPtr(p.OnClick)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneQrCodeAtomPtr(p *atoms.QrCodeAtom) *atoms.QrCodeAtom {
	if p == nil {
		return nil
	}
	cp := *p
	cp.OnClick = cloneActionTriggerPtr(p.OnClick)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}

func cloneMediaPagerAtomPtr(p *atoms.MediaPagerAtom) *atoms.MediaPagerAtom {
	if p == nil {
		return nil
	}
	cp := *p
	if p.Items != nil {
		items := make([]atoms.ImageAtom, len(p.Items))
		for i, img := range p.Items {
			items[i] = cloneImageAtom(img)
		}
		cp.Items = items
	}
	cp.AutoAdvanceMs = clonePtr(p.AutoAdvanceMs)
	cp.ShowIndicators = clonePtr(p.ShowIndicators)
	cp.CornerRadius = cloneCornerRadiusPtr(p.CornerRadius)
	cp.OnPageClick = cloneActionTriggerPtr(p.OnPageClick)
	cp.Layout = cloneLayoutConfigPtr(p.Layout)
	return &cp
}
