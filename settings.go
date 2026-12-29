package main

import (
	"image"
	"path/filepath"
	"strings"

	"gioui.org/font"
	"gioui.org/layout"
	"gioui.org/widget"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

var keyEd = &widget.Editor{SingleLine: true, Mask: '•'}

func setting(f func()) {
	mu.Lock()
	f()
	save()
	mu.Unlock()
	applyTheme(cfg.Theme)
}

func themeCard(t Theme) W {
	return tap("theme"+t.Name, func() { setting(func() { cfg.Theme = t.Name }) }, func(gtx C, h float32) D {
		s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(112))
		defer crop(gtx, s, radius).Pop()
		rect(gtx, rgb(t.bg), image.Rectangle{Max: s})
		// A tiny launcher in the theme's own colours.
		bar := gtx.Dp(34)
		rect(gtx, rgb(t.side), image.Rect(0, 0, bar, s.Y))
		for i := range 4 {
			c := rgb(t.btn)
			if i == 0 {
				c = rgb(t.accent)
			}
			at(gtx, gtx.Dp(9), gtx.Dp(12)+i*gtx.Dp(16), func(gtx C) D { round(gtx, c, image.Pt(gtx.Dp(16), gtx.Dp(8)), 3); return D{} })
		}
		at(gtx, bar+gtx.Dp(12), gtx.Dp(12), func(gtx C) D {
			round(gtx, rgb(t.card), image.Pt(s.X-bar-gtx.Dp(24), gtx.Dp(50)), 6)
			at(gtx, gtx.Dp(10), gtx.Dp(28), func(gtx C) D { round(gtx, rgb(t.accent), image.Pt(gtx.Dp(38), gtx.Dp(13)), 4); return D{} })
			at(gtx, gtx.Dp(10), gtx.Dp(12), func(gtx C) D { round(gtx, rgb(t.dim), image.Pt(gtx.Dp(62), gtx.Dp(6)), 3); return D{} })
			return D{}
		})
		at(gtx, bar+gtx.Dp(12), gtx.Dp(76), txt(t.Name, 14, rgb(t.fg), font.SemiBold, 1))
		on := t.Name == theme.Name
		if on {
			outline(gtx, accent, s, radius, 2.5)
			at(gtx, s.X-gtx.Dp(32), s.Y-gtx.Dp(34), icon(md.ActionCheckCircle, 20, rgb(t.accent)))
		} else {
			outline(gtx, mix(line, alpha(fg, 90), h), s, radius, 1)
		}
		return D{Size: s}
	})
}

func settings(gtx C) D {
	flag := func(id, name, sub string, on bool, flip func()) W {
		return spread(col(2, txt(name, 14, fg, font.SemiBold, 1), note2(sub)), toggle(id, on, func() { setting(flip) }))
	}
	group := func(name string, ws ...W) W { return col(12, heading(name), full(panel(card, 20, col(18, ws...)))) }
	keyNote := "CurseForge needs its own free key before it lets Rex search there."
	if cfg.CFKey != "" {
		keyNote = "A key is saved. Paste a new one to replace it."
	}
	saveKey := func() {
		k := strings.TrimSpace(keyEd.Text())
		if k == "" {
			return
		}
		setting(func() { cfg.CFKey = k })
		keyEd.SetText("")
		note("ok", "CurseForge key saved")
	}
	ws := []W{
		title("Settings"),
		col(12, heading("Theme"), func(gtx C) D {
			return grid(gtx, 190, 12, len(themes), func(i int) W { return themeCard(themes[i]) })
		}),
		group("Look and sound",
			flag("glass", "Glass panels", "See-through panels over a wash of the theme's colors. Needs a dark theme.", cfg.Glass, func() { cfg.Glass = !cfg.Glass }),
			flag("anim", "Animations", "Turn off for a still interface that uses a little less power.", !cfg.NoAnim, func() { cfg.NoAnim = !cfg.NoAnim }),
			spread(txt("Sounds", 14, fg, font.SemiBold, 1), segments("vol", []string{"Off", "Quiet", "Loud"}, 2-cfg.Volume, func(i int) {
				setting(func() { cfg.Volume = 2 - i })
				sound("ok")
			}))),
		group("Home",
			flag("news", "Minecraft updates", "The newest releases, next to your play time.", !cfg.NoNews, func() { cfg.NoNews = !cfg.NoNews }),
			flag("packs", "Popular modpacks", "A shelf of packs at the bottom of Home.", !cfg.NoPacks, func() { cfg.NoPacks = !cfg.NoPacks })),
		group("CurseForge", note2(keyNote), func(gtx C) D {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Flexed(1, field(keyEd, "API key", md.CommunicationVPNKey, nil, saveKey)),
				layout.Rigid(gap(8)), layout.Rigid(button("savekey", "Save", primary, nil, saveKey)), layout.Rigid(gap(8)),
				layout.Rigid(button("getkey", "Get a key", plain, md.ActionOpenInNew, func() { openLink("https://console.curseforge.com") })))
		}),
		group("Files", spread(col(2, txt("Data folder", 14, fg, font.SemiBold, 1), note2(root)),
			row(8, button("trash", "Trash", plain, md.ActionDelete, func() { openPath(filepath.Join(root, "trash")) }), button("data", "Open", plain, md.FileFolderOpen, func() { openPath(root) })))),
		col(3, meta1("Rex Launcher "+version), meta1("Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.")),
	}
	return pad(28, 0, 0, 0, longList("settings", len(ws), 28, 28, func(i int) W { return atMost(860, ws[i]) }))(gtx)
}
