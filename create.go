package main

import (
	"image"
	"strings"

	"gioui.org/font"
	"gioui.org/layout"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

var (
	nameEd, verEd, codeEd = newEditor(), newEditor(), newEditor()
	newTab                int
	newVer, newPin        string
	newLoader             = "fabric"
	newRAM                int
	snaps                 bool
	loaders               = []string{"", "fabric", "neoforge", "forge", "quilt"}
)

func openCreate(t int) {
	newTab, newVer, newPin, newRAM = t, "", "", defaultRAM()
	nameEd.SetText("")
	verEd.SetText("")
	codeEd.SetText("")
	lists["vers"] = nil
	show("modal", "create")
}

// defaultRAM is a third of the PC's memory, between 2 and 6 GB.
func defaultRAM() int { return max(2048, min(6144, systemRAM()/3/512*512)) }

func createDialog(gtx C) D {
	inside, act := createForm()
	if newTab == 1 {
		inside, act = importForm()
	}
	return dialog("New instance", col(18, segments("newtab", []string{"From scratch", "Import"}, newTab, func(i int) { newTab = i }), func(gtx C) D {
		gtx.Constraints.Max.Y -= gtx.Dp(130) // room for the buttons
		return inside(gtx)
	}), closeButton("Cancel"), act)(gtx)
}

func createForm() (W, W) {
	vs := versionList()
	if newVer == "" && len(vs) > 0 {
		newVer = versions[0]
	}
	q := strings.TrimSpace(verEd.Text())
	var shown []string
	for _, v := range vs {
		if q == "" || strings.HasPrefix(v, q) {
			shown = append(shown, v)
		}
	}
	latest := ""
	if len(versions) > 0 {
		latest = versions[0]
	}
	verList := longList("vers", len(shown), 0, 0, func(i int) W {
		v := shown[i]
		return tap("ver"+v, func() { newVer, newPin = v, "" }, func(gtx C, h float32) D {
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			on := v == newVer
			return layout.Background{}.Layout(gtx, func(gtx C) D {
				c := wash(.07, h)
				if on {
					c = wash(.13, 1)
				}
				round(gtx, c, gtx.Constraints.Min, 6)
				return D{Size: gtx.Constraints.Min}
			}, pad(6, 10, 7, 10, func(gtx C) D {
				um.Lock()
				at := releaseAt[v]
				um.Unlock()
				note := meta1(ago(at))
				if v == latest {
					note = pill("Latest", accent)
				}
				if on {
					note = icon(icCheck, 18, accent)
				}
				return spread(txt(v, 14, fg, font.Medium, 1), note)(gtx)
			}))
		})
	})
	var names []string
	active := 0
	for i, l := range loaders {
		names = append(names, loadName[l])
		if l == newLoader {
			active = i
		}
	}
	name := strings.TrimSpace(nameEd.Text())
	hint := strings.TrimSpace(loadName[newLoader] + " " + newVer)
	make1 := func() { makeInstance(name, hint) }
	form := []W{
		labelled("Name", field(nameEd, hint, nil, nil, make1)),
		col(7, spread(txt("Minecraft version", 13, dim, font.Medium, 1), row(8, meta1("Snapshots"), toggle("snaps", snaps, func() { snaps = !snaps; lists["vers"] = nil }))),
			field(verEd, "Find a version", md.ActionSearch, func() { lists["vers"] = nil }, nil),
			func(gtx C) D {
				s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(110))
				round(gtx, well(), s, 8)
				outline(gtx, wash(.12, 1), s, 8, 1)
				gtx.Constraints = layout.Exact(s)
				if len(vs) == 0 {
					return layout.Center.Layout(gtx, meta1("Loading versions"))
				}
				if len(shown) == 0 {
					return layout.Center.Layout(gtx, meta1("No version starts with \""+q+"\""))
				}
				pad(5, 5, 5, 5, verList)(gtx)
				return D{Size: s}
			}),
		labelled("Mod loader", func(gtx C) D {
			ws := []W{segments("newloader", names, active, func(i int) { newLoader, newPin = loaders[i], "" })}
			return row(10, ws...)(gtx)
		}),
	}
	if newLoader != "" {
		form = append(form, spread(txt(loadName[newLoader]+" version", 13, dim, font.Medium, 1), pinChoice("newpin", newLoader, newVer, newPin, func(p string) { newPin = p })))
	}
	form = append(form, ramSlider("newram", newRAM, func(v int) { newRAM = v }))
	return inDialog("form", 560, 16, form), button("make", "Create", primary, md.ContentAdd, make1)
}

func makeInstance(name, hint string) {
	if newVer == "" {
		note("error", "The version list hasn't loaded yet. Check your internet connection")
		return
	}
	if name == "" {
		name = freeName(hint)
	}
	mu.Lock()
	taken := find(name).Name != ""
	mu.Unlock()
	switch {
	case !nameRe.MatchString(name) || strings.Trim(name, ". ") == "":
		note("error", "Use letters, numbers, spaces, dots, dashes and underscores, up to 32 characters")
		return
	case taken:
		note("error", "You already have an instance called "+name)
		return
	}
	addInstance(Instance{Name: name, Look: freshLook(name), Version: newVer, Loader: newLoader, Pin: newPin, RAM: newRAM})
	modal = ""
	show("instance", name)
}

func importForm() (W, W) {
	card2 := func(id string, ic []byte, name, sub string, act func()) W {
		return tap(id, act, func(gtx C, h float32) D {
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			return layout.Background{}.Layout(gtx, func(gtx C) D {
				round(gtx, mix(card, alpha(fg, max(card.A, 60)), .04+h*.07), gtx.Constraints.Min, radius)
				return D{Size: gtx.Constraints.Min}
			}, pad(14, 14, 14, 16, func(gtx C) D {
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(icon(ic, 24, accent)), layout.Rigid(gap(16)),
					layout.Flexed(1, col(2, txt(name, 15, fg, font.SemiBold, 1), note2(sub))))
			}))
		})
	}
	code := func() {
		c := strings.TrimSpace(codeEd.Text())
		if c == "" {
			note("error", "Paste a share code first")
			return
		}
		modal = ""
		job("code", "Import share code", func() error { return importCode(c) })
	}
	return col(12,
		card2("impfile", md.EditorInsertDriveFile, "Modpack file", "A .mrpack from Modrinth or a .zip from CurseForge. You can also drag it onto the window.", func() {
			modal = ""
			go func() { addFiles(Instance{}, pickFiles("Modpacks", "*.mrpack;*.zip", false)) }()
		}),
		card2("impmc", md.FileFolder, "My current .minecraft", "Copies your worlds, settings and mods into a new instance. The original stays as it is.", func() {
			if len(versionList()) == 0 {
				note("error", "The version list hasn't loaded yet. Check your internet connection")
				return
			}
			in := Instance{Name: freeName("My Minecraft"), Version: newVer, Loader: newLoader, RAM: defaultRAM()}
			if in.Version == "" {
				in.Version = versions[0]
			}
			modal = ""
			addInstance(in)
			job("vanilla", "Copy .minecraft", func() error { return importVanilla(in) })
		}),
		spread(note2("Version for the .minecraft copy"), row(8, choice("mcloader", "", loadName[newLoader], 150, func() (o []option) {
			for _, l := range loaders {
				o = append(o, option{Name: loadName[l], On: l == newLoader, Pick: func() { newLoader = l }})
			}
			return
		}), choice("mcver", "", orLatest(newVer), 170, func() (o []option) {
			for _, v := range versionList() {
				o = append(o, option{Name: v, On: v == newVer, Pick: func() { newVer = v }})
			}
			return
		}))),
		labelled("Share code from a friend", field(codeEd, "REX-...", md.SocialShare, nil, code))), button("impcode", "Import code", primary, md.FileFileDownload, code)
}

func orLatest(v string) string {
	if v == "" {
		return "latest"
	}
	return v
}
