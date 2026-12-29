package main

import (
	"embed"
	"image/color"

	"gioui.org/font"
	"gioui.org/font/gofont"
	"gioui.org/font/opentype"
	"gioui.org/widget/material"
)

//go:embed assets/fonts/*.ttf
var fontFiles embed.FS

type Theme struct {
	Name                                      string
	bg, side, card, btn, accent, ink, fg, dim uint32 // ink is the text colour on accent
}

var themes = []Theme{
	{"Graphite", 0x121314, 0x18191b, 0x1d1f21, 0x2a2d30, 0x7cc653, 0x0f1a08, 0xf0f1ef, 0x989c9d},
	{"Midnight", 0x0e1118, 0x141823, 0x1a1f2d, 0x272e41, 0xffb224, 0x1f1400, 0xeceff6, 0x939bb0},
	{"Nether", 0x150b0b, 0x1e1010, 0x271616, 0x3b2220, 0xff7a45, 0x240a00, 0xf8ebe6, 0xb8978f},
	{"The End", 0x0e0b14, 0x15111f, 0x1d182a, 0x2d2541, 0xd3a4ff, 0x1d0a30, 0xefeaf7, 0xa297b6},
	{"Overworld", 0x0c1511, 0x111d17, 0x17261e, 0x233a2e, 0x5fd39a, 0x04200f, 0xe9f5ee, 0x8fb0a0},
	{"Ocean", 0x08141d, 0x0d1d29, 0x122635, 0x1b394e, 0x46c8ef, 0x00202c, 0xe7f5fb, 0x8bafc1},
	{"Snow", 0xf3f5f7, 0xe9edf1, 0xffffff, 0xdfe4ea, 0x2466d6, 0xffffff, 0x14181f, 0x5a6473},
}

var (
	th                            *material.Theme
	theme                         = themes[0]
	bg, side, card, btnc, line    color.NRGBA
	accent, ink, fg, dim, floated color.NRGBA
	red, amber, green             color.NRGBA
	white                         = rgb(0xffffff)
	dark                          = true
)

func rgb(v uint32) color.NRGBA { return color.NRGBA{uint8(v >> 16), uint8(v >> 8), uint8(v), 255} }

func alpha(c color.NRGBA, a uint8) color.NRGBA { c.A = a; return c }

func mix(a, b color.NRGBA, t float32) color.NRGBA {
	f := func(x, y uint8) uint8 { return uint8(float32(x) + (float32(y)-float32(x))*t) }
	return color.NRGBA{f(a.R, b.R), f(a.G, b.G), f(a.B, b.B), f(a.A, b.A)}
}

func fonts() (out []font.FontFace) {
	for w, n := range map[font.Weight]string{font.Normal: "400", font.Medium: "500", font.SemiBold: "600", font.Bold: "700"} {
		b, _ := fontFiles.ReadFile("assets/fonts/onest-" + n + ".ttf")
		if f, err := opentype.Parse(b); err == nil {
			out = append(out, font.FontFace{Font: font.Font{Typeface: "Onest", Weight: w}, Face: f})
		}
	}
	return append(out, gofont.Collection()...)
}

func applyTheme(name string) {
	theme = themes[0]
	for _, t := range themes {
		if t.Name == name {
			theme = t
		}
	}
	bg, side, card, btnc = rgb(theme.bg), rgb(theme.side), rgb(theme.card), rgb(theme.btn)
	accent, ink, fg, dim = rgb(theme.accent), rgb(theme.ink), rgb(theme.fg), rgb(theme.dim)
	dark = theme.Name != "Snow"
	line = mix(bg, fg, .1)
	floated = mix(card, fg, .015)
	red, amber, green = rgb(0xf26d6d), rgb(0xf0b13f), rgb(0x62c370)
	if !dark {
		line, floated = mix(bg, fg, .14), white
		red, amber, green = rgb(0xc93434), rgb(0x9a6400), rgb(0x23803a)
	}
	if cfg.Glass && dark {
		side, card, btnc, line = rgba(0x0a0c11, 150), rgba(0xffffff, 8), rgba(0xffffff, 20), rgba(0xffffff, 18)
		dim = rgb(0xbcc3cf)
	}
	th.Palette = material.Palette{Bg: bg, Fg: fg, ContrastBg: accent, ContrastFg: ink}
	tintTitle(mix(bg, rgb(theme.side), 1), dark)
}

// wash is a hover or selection tint: t is how strong, show fades it in.
func wash(t, show float32) color.NRGBA {
	if cfg.Glass && dark {
		return alpha(white, uint8(t*95*show))
	}
	if !dark {
		t *= 1.7
	}
	c := mix(card, fg, t)
	c.A = uint8(255 * show)
	return c
}

// stain is a quiet coloured background.
func stain(c color.NRGBA, t float32) color.NRGBA { return mix(alpha(card, 255), c, t) }

func rgba(v uint32, a uint8) color.NRGBA { return alpha(rgb(v), a) }
