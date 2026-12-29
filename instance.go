package main

import (
	"errors"
	"fmt"
	"image"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"time"

	"gioui.org/font"
	"gioui.org/layout"
	"gioui.org/widget"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

var (
	renameEd, argsEd   = newEditor(), newEditor()
	serverEd, filterEd = newEditor(), newEditor()
	itemKind           = "mod"
	logLevel           int
	scoutTo            string

	pins   = map[string][]string{} // loader+version -> builds, guarded by um
	pinsAt = map[string]time.Time{}
)

func instancePage(gtx C, in Instance) D {
	f := filesFor(in)
	count := len(f.Items["mod"]) + len(f.Items["resourcepack"]) + len(f.Items["shader"])
	names := []string{"Content", "Worlds", "Screenshots", "Log", "Fix", "Settings"}
	head := pad(28, 28, 0, 28, col(18, instHead(in), tabs("tab", names, []int{count, len(f.Worlds), len(f.Shots), 0, 0, 0}, tab, func(i int) {
		tab = i
		lists["inst"] = nil
	})))
	pages := []func(Instance, *Files) W{contentTab, worldsTab, shotsTab, logTab, fixTab, instSettings}
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx, layout.Rigid(head), layout.Flexed(1, pad(18, 0, 0, 0, pages[tab](in, f))))
}

func instHead(in Instance) W {
	meta := []string{"Minecraft " + in.Version, loadName[in.Loader], lastOpened(in)}
	if in.Played >= 60 {
		meta = append(meta, hours(in.Played)+" total")
	}
	more := func() []option {
		return []option{
			{Name: "Open game folder", Icon: md.FileFolderOpen, Pick: func() { openPath(gameDir(in)) }},
			{Name: "Copy share code", Icon: md.SocialShare, Pick: func() { job("share:"+in.Name, "Share "+in.Name, func() error { return export(in) }) }},
			{Name: "Duplicate", Icon: md.ContentContentCopy, Pick: func() {
				job("copy:"+in.Name, "Duplicate "+in.Name, func() error { return duplicateInstance(in) })
			}},
			{Name: "Delete", Icon: md.ActionDelete, Bad: true, Pick: func() { show("modal", "delete") }},
		}
	}
	return spread(func(gtx C) D {
		return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(instThumb(in, 76, 12)), layout.Rigid(gap(18)),
			layout.Flexed(1, col(3, txt(in.Name, 28, fg, font.Bold, 1), txt(strings.Join(meta, "   "), 14, dim, font.Normal, 1))))
	}, row(8, boostButton(in, 44), playButton("playinst", in, 44, 140),
		dropdown("more", -210, false, func(bool) W {
			return button("more", "", plain, md.NavigationMoreHoriz, func() { flipMenu("more") })
		}, more)))
}

func contentTab(in Instance, f *Files) W {
	if in.Loader == "" && itemKind == "mod" {
		itemKind = "resourcepack"
	}
	names, ids := []string{}, []string{}
	for _, k := range kinds[1:] {
		if k != "mod" || in.Loader != "" {
			names, ids = append(names, fmt.Sprintf("%s  %d", kindName[k], len(f.Items[k]))), append(ids, k)
		}
	}
	um.Lock()
	ups := updatesOf[in.Name]
	um.Unlock()
	lookForUpdates(in)
	q := strings.ToLower(strings.TrimSpace(filterEd.Text()))
	var items []Item
	for _, it := range f.Items[itemKind] {
		if q == "" || strings.Contains(strings.ToLower(it.Title+" "+it.File), q) {
			items = append(items, it)
		}
	}
	add := button("addcontent", "Add "+strings.ToLower(kindName[itemKind]), primary, md.ContentAdd, func() {
		query.Kind, query.For = itemKind, in.Name
		show("discover", "")
		search(false)
	})
	left := []W{segments("kind", names, slices.Index(ids, itemKind), func(i int) { itemKind = ids[i]; lists["inst"] = nil })}
	right := []W{}
	if itemKind == "mod" && len(ups) > 0 {
		word := fmt.Sprintf("Update %d mods", len(ups))
		if len(ups) == 1 {
			word = "Update 1 mod"
		}
		right = append(right, button("updateall", word, plain, md.ActionSystemUpdateAlt, func() {
			job("update:"+in.Name, "Update mods", func() error { defer rescan(in.Name); return updateMods(in) })
		}))
	}
	right = append(right, add, dropdown("modmenu", -240, false, func(bool) W {
		return button("modmenu", "", plain, md.NavigationMoreVert, func() { flipMenu("modmenu") })
	}, func() []option {
		o := []option{
			{Name: "Add files from this PC", Icon: md.EditorInsertDriveFile, Pick: func() { go func() { addFiles(in, pickFiles("Mods and packs", "*.jar;*.zip", true)) }() }},
			{Name: "Open folder", Icon: md.FileFolderOpen, Pick: func() { openPath(filepath.Join(gameDir(in), folders[itemKind])) }},
		}
		if in.Loader != "" {
			o = append(o, option{Name: "Check for updates", Icon: md.NavigationRefresh, Pick: func() { forgetUpdates(in.Name); note("info", "Checking for mod updates") }})
			if f.Undo {
				o = append(o, option{Name: "Undo last mod change", Icon: md.ContentUndo, Pick: func() {
					job("undo:"+in.Name, "Undo", func() error {
						defer rescan(in.Name)
						if !closed(in) {
							return errors.New("close the game first")
						}
						return undo(in)
					})
				}})
			}
		}
		return o
	}))
	bar := pad(0, 28, 14, 28, spread(row(12, left...), row(8, right...)))
	all := len(f.Items[itemKind])
	return func(gtx C) D {
		rows := longList("inst", len(items), 28, 4, func(i int) W { return itemRow(in, items[i], ups) })
		switch {
		case !f.Ready:
			rows = pad(0, 28, 0, 28, col(8, bone(0, 58), bone(0, 58), bone(0, 58), bone(0, 58)))
		case all == 0:
			sub := "Browse Modrinth and CurseForge, or drag files onto this window."
			rows = empty(md.ActionExtension, "No "+strings.ToLower(kindName[itemKind])+" yet", sub, nil)
		case len(items) == 0:
			rows = empty(md.ActionSearch, "Nothing matches \""+filterEd.Text()+"\"", "Try part of the name.", nil)
		}
		c := []layout.FlexChild{layout.Rigid(bar)}
		if all > 6 {
			c = append(c, layout.Rigid(pad(0, 28, 12, 28, field(filterEd, "Filter "+strings.ToLower(kindName[itemKind]), md.ActionSearch, nil, nil))))
		}
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx, append(c, layout.Flexed(1, rows))...)
	}
}

func itemRow(in Instance, it Item, ups map[string]MV) W {
	id := in.Name + "/" + it.Kind + "/" + strings.TrimSuffix(it.File, ".disabled")
	c, sub := fg, bytesText(it.Size)
	if it.Version != "" {
		sub = it.Version + "   " + sub
	}
	if !it.On {
		c, sub = dim, "Off   "+sub
	}
	right := []W{}
	if v, ok := ups[it.File]; ok && it.On {
		right = append(right, tip("up"+id, "Update to "+v.Number, button("up"+id, "Update", plain, nil, func() {
			job("up:"+id, "Update "+it.Title, func() error { defer rescan(in.Name); return updateMods(in, it.File) })
		})))
	}
	right = append(right, toggle("on"+id, it.On, func() {
		go func() {
			if err := setEnabled(in, it, !it.On); err != nil {
				note("error", err.Error())
			}
		}()
	}), iconButton("del"+id, "Delete", md.ActionDelete, func() {
		go func() {
			if err := removeItem(in, it); err != nil {
				note("error", err.Error())
				return
			}
			if it.Kind == "mod" {
				note("ok", it.Title+" deleted. Undo is in the menu above the list")
			} else {
				note("ok", it.Title+" deleted")
			}
		}()
	}))
	return func(gtx C) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, card, gtx.Constraints.Min, 9)
			return D{Size: gtx.Constraints.Min}
		}, pad(9, 8, 9, 12, spread(func(gtx C) D {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(thumb(it.IconKey, it.Title, 40, 8)), layout.Rigid(gap(12)),
				layout.Flexed(1, col(1, txt(it.Title, 14, c, font.SemiBold, 1), meta1(sub))))
		}, row(8, right...))))
	}
}

func worldsTab(in Instance, f *Files) W {
	ws := []W{spread(heading("Worlds"), row(8,
		button("backupnow", "Back up now", plain, md.ActionBackup, func() {
			job("backup:"+in.Name, "Back up worlds", func() error {
				defer rescan(in.Name)
				if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) {
					return errors.New("close the game first, so the backup isn't half-written")
				}
				if err := backup(in); err != nil {
					return err
				}
				say("Worlds backed up")
				return nil
			})
		}), button("savesfolder", "Open folder", plain, md.FileFolderOpen, func() { openPath(filepath.Join(gameDir(in), "saves")) })))}
	if len(f.Worlds) == 0 && f.Ready {
		ws = append(ws, empty(md.SocialPublic, "No worlds yet", "Worlds you make in this instance show up here. They're backed up every time you press Play.", nil))
	} else {
		ws = append(ws, func(gtx C) D {
			return grid(gtx, 300, 12, len(f.Worlds), func(i int) W {
				w := f.Worlds[i]
				return tap("world"+w.Dir, func() { openPath(filepath.Join(gameDir(in), "saves", w.Dir)) }, func(gtx C, h float32) D {
					return full(panel(mix(card, alpha(fg, max(card.A, 60)), h*.07), 12, func(gtx C) D {
						return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(thumb(w.IconKey, w.Name, 52, 8)), layout.Rigid(gap(14)),
							layout.Flexed(1, col(2, txt(w.Name, 15, fg, font.SemiBold, 1), meta1(ago(w.Last)+"   "+bytesText(w.Size)))))
					}))(gtx)
				})
			})
		})
	}
	if len(f.Backups) > 0 {
		ws = append(ws, pad(10, 0, 0, 0, col(3, heading("Backups"), note2("Made each time you press Play. The newest five are kept."))))
		for _, b := range f.Backups {
			ws = append(ws, full(panel(card, 12, spread(col(1, txt(b.At.Format("Monday 2 January, 15:04"), 14, fg, font.SemiBold, 1), meta1(ago(b.At)+"   "+bytesText(b.Size))),
				button("restore"+b.File, "Restore", plain, md.ActionRestore, func() { restoreFile = b; show("modal", "restore") })))))
		}
	}
	return longList("inst", len(ws), 28, 12, func(i int) W { return ws[i] })
}

func shotsTab(in Instance, f *Files) W {
	if len(f.Shots) == 0 && f.Ready {
		return empty(md.ImagePhotoCamera, "No screenshots yet", "Press F2 in the game to take one.", nil)
	}
	const per = 3
	rows := (len(f.Shots) + per - 1) / per
	return longList("inst", rows, 28, 14, func(r int) W {
		return func(gtx C) D {
			part := f.Shots[r*per : min(len(f.Shots), r*per+per)]
			s := gtx.Dp(14)
			w := (gtx.Constraints.Max.X - s*(per-1)) / per
			sz := image.Pt(w, w*9/16)
			for i, x := range part {
				at(gtx, i*(w+s), 0, tap("shot"+x.Path, func() { showFile(x.Path) }, func(gtx C, h float32) D {
					defer crop(gtx, sz, radius).Pop()
					rect(gtx, card, image.Rectangle{Max: sz})
					if o, ok := remote("file:"+x.Path, 640); ok {
						cover(gtx, o, sz)
					}
					rect(gtx, rgba(0, uint8(120*h)), image.Rectangle{Max: sz})
					if h > 0 {
						at(gtx, gtx.Dp(12), sz.Y-gtx.Dp(30), txt(ago(x.At), 13, rgba(0xffffff, uint8(255*h)), font.Medium, 1))
					}
					return D{Size: sz}
				}))
			}
			return D{Size: image.Pt(gtx.Constraints.Max.X, sz.Y)}
		}
	})
}

func logTab(in Instance, f *Files) W {
	if len(f.Log) == 0 && f.Ready {
		return empty(md.ActionDescription, "No log yet", "The game writes one the first time you play this instance.", nil)
	}
	var ls []LogLine
	for _, l := range f.Log {
		if logLevel == 0 || logLevel == 1 && (l.Level == "WARN" || l.Level == "ERROR") || logLevel == 2 && l.Level == "ERROR" {
			ls = append(ls, l)
		}
	}
	bar := pad(0, 28, 14, 28, spread(row(12, segments("log", []string{"Everything", "Warnings", "Errors"}, logLevel, func(i int) { logLevel = i; lists["log"] = nil }), meta1("Updated "+ago(f.LogAt))),
		row(8, button("copylog", "Copy", plain, md.ContentContentCopy, func() {
			var b strings.Builder
			for _, l := range ls {
				b.WriteString(l.Text + "\n")
			}
			copyText(b.String(), "Log copied")
		}), button("logfolder", "Open folder", plain, md.FileFolderOpen, func() { openPath(filepath.Join(gameDir(in), "logs")) }))))
	if lists["log"] == nil {
		lists["log"] = &widget.List{List: layout.List{Axis: layout.Vertical, ScrollToEnd: true}}
	}
	return func(gtx C) D {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx, layout.Rigid(bar), layout.Flexed(1, pad(0, 28, 28, 28, func(gtx C) D {
			s := gtx.Constraints.Max
			round(gtx, mix(bg, rgb(0), .3), s, radius)
			if !dark {
				round(gtx, card, s, radius)
			}
			if len(ls) == 0 {
				return empty(md.NavigationCheck, "Nothing here", "This log has no lines at that level.", nil)(gtx)
			}
			pad(12, 4, 12, 8, longList("log", len(ls), 8, 1, func(i int) W {
				c := dim
				switch ls[i].Level {
				case "WARN":
					c = amber
				case "ERROR":
					c = red
				}
				return func(gtx C) D { return mono(ls[i].Text, 12, c)(gtx) }
			}))(gtx)
			return D{Size: s}
		})))
	}
}

func fixTab(in Instance, f *Files) W {
	mu.Lock()
	diag, det, r := diagnosis, detective, scout
	hunting := len(suspects) > 0
	mine := detIn.Name == in.Name
	left := len(suspects)
	mu.Unlock()
	guard := func(f func()) func() {
		return func() {
			go func() {
				if !closed(in) {
					note("error", "Close the game first")
					return
				}
				mu.Lock()
				f()
				mu.Unlock()
				rescan(in.Name)
				redraw()
			}()
		}
	}
	block := func(head, sub string, ws ...W) W {
		return full(panel(card, 20, col(14, append([]W{col(4, heading(head), note2(sub))}, ws...)...)))
	}
	ws := []W{block("Crash Doctor", "Rex reads every crash by itself and says what went wrong here.",
		body(diag), button("readlog", "Read the last log", plain, md.ActionDescription, func() {
			go func() {
				b, err := os.ReadFile(filepath.Join(gameDir(in), "logs", "latest.log"))
				mu.Lock()
				if err != nil {
					diagnosis = "There's no log yet. Play this instance first."
				} else {
					diagnosis = diagnose(string(b))
				}
				mu.Unlock()
				redraw()
			}()
		}))}
	if in.Loader != "" {
		var act W
		switch {
		case hunting && !mine:
			act = note2("Busy with another instance right now.")
		case hunting:
			act = col(14, row(8, pill(fmt.Sprintf("%d suspects left", left), accent)), body(det), row(8,
				button("detplay", "Play", primary, md.AVPlayArrow, func() { play(in) }),
				button("detyes", "Still crashes", plain, nil, guard(func() { detectAnswer(true) })),
				button("detno", "Works now", plain, nil, guard(func() { detectAnswer(false) })),
				button("detstop", "Stop", ghost, nil, guard(detectStop))))
		default:
			ws2 := []W{}
			if mine && strings.HasPrefix(det, "Culprit") {
				ws2 = append(ws2, txt(det, 14, accent, font.SemiBold, 0))
			}
			act = col(14, append(ws2, button("detstart", "Find the broken mod", primary, md.ActionSearch, guard(func() { detectStart(in) })))...)
		}
		ws = append(ws, block("Mod Detective", "Finds the one mod that breaks your game. It switches half of them off, you play, and it narrows down from the result. Usually five or six rounds.", act))

		vs := versionList()
		if scoutTo == "" || !slices.Contains(vs, scoutTo) {
			scoutTo = ""
			for _, v := range vs {
				if v != in.Version {
					scoutTo = v
					break
				}
			}
		}
		sc := []W{row(8, choice("scoutto", "To", scoutTo, 200, func() (o []option) {
			for _, v := range vs {
				o = append(o, option{Name: v, On: v == scoutTo, Pick: func() { scoutTo = v }})
			}
			return
		}), button("scout", "Check my mods", primary, nil, func() {
			target := scoutTo
			if target != "" {
				job("scout:"+in.Name, "Check "+target, func() error { return scoutVersion(in, target) })
			}
		}))}
		if r.From == in.Name {
			sc = append(sc, row(8, pill(fmt.Sprintf("%d ready for %s", len(r.Ready), r.Target), green), pill(fmt.Sprintf("%d missing", len(r.Missing)), amber)))
			if len(r.Missing) > 0 {
				sc = append(sc, note2("Missing: "+strings.Join(r.Missing, ", ")))
			}
			if len(r.Ready) > 0 {
				sc = append(sc, button("clone", "Make a "+r.Target+" copy", primary, md.ContentContentCopy, func() {
					job("clone:"+in.Name, "Make "+r.Target+" copy", func() error { return upgradeCopy(in, r) })
				}))
			}
		}
		ws = append(ws, block("Version Scout", "See which mods are ready for another Minecraft version, then make a copy on it. This instance stays as it is.", sc...))
	}
	return longList("inst", len(ws), 28, 14, func(i int) W { return atMost(820, ws[i]) })
}

func pinsFor(loader, version string) []string {
	k := loader + " " + version
	um.Lock()
	defer um.Unlock()
	if pins[k] == nil && time.Since(pinsAt[k]) > 20*time.Second && loader != "" && version != "" {
		pinsAt[k] = time.Now()
		go func() {
			if l, err := loaderVersions(loader, version); err == nil {
				if l == nil {
					l = []string{}
				}
				um.Lock()
				pins[k] = l
				um.Unlock()
				redraw()
			}
		}()
	}
	return pins[k]
}

// pinChoice picks a loader build. Empty means whatever is newest.
func pinChoice(id, loader, version, now string, set func(string)) W {
	val := now
	if val == "" {
		val = "Newest"
	}
	return choice(id, "", val, 240, func() []option {
		o := []option{{Name: "Newest", On: now == "", Pick: func() { set("") }}}
		for _, p := range pinsFor(loader, version) {
			o = append(o, option{Name: p, On: p == now, Pick: func() { set(p) }})
		}
		return o
	})
}

func ramSlider(id string, mb int, set func(int)) W {
	total := systemRAM()
	hi := max(4096, total/1024*1024)
	sub := fmt.Sprintf("This PC has %d GB. Vanilla needs 2 to 4, most modpacks 6 to 8.", (total+512)/1024)
	c := dim
	if mb > total*3/4 {
		sub, c = "That leaves little for Windows, which can make the game slower.", amber
	}
	return col(6, spread(txt("Memory", 13, dim, font.Medium, 1), txt(fmt.Sprintf("%.1f GB", float64(mb)/1024), 14, fg, font.SemiBold, 1)),
		slider(id, mb, 1024, hi, 512, set), txt(sub, 13, c, font.Normal, 0))
}

func instSettings(in Instance, f *Files) W {
	group := func(ws ...W) W { return full(panel(card, 20, col(18, ws...))) }
	name := strings.TrimSpace(renameEd.Text())
	saveName := func() {
		mu.Lock()
		taken := find(name).Name
		mu.Unlock()
		switch {
		case name == in.Name:
		case !nameRe.MatchString(name) || strings.Trim(name, ". ") == "":
			note("error", "Use letters, numbers, spaces, dots, dashes and underscores, up to 32 characters")
		case taken != "" && taken != in.Name:
			note("error", "Another instance already has that name")
		default:
			job("rename:"+in.Name, "Rename", func() error {
				err := renameInstance(in, name)
				if err == nil {
					goTo("instance", name)
				}
				return err
			})
		}
	}
	nameRow := []layout.FlexChild{layout.Flexed(1, field(renameEd, "Name", nil, nil, saveName))}
	if name != in.Name {
		nameRow = append(nameRow, layout.Rigid(gap(8)), layout.Rigid(button("rename", "Rename", primary, nil, saveName)))
	}
	ws := []W{
		group(labelled("Name", func(gtx C) D { return layout.Flex{Alignment: layout.Middle}.Layout(gtx, nameRow...) }),
			labelled("Cover", row(12, func(gtx C) D {
				s := image.Pt(gtx.Dp(168), gtx.Dp(80))
				defer crop(gtx, s, 8).Pop()
				cover(gtx, coverOf(in), s)
				return D{Size: s}
			}, button("shuffle", "New landscape", plain, md.NavigationRefresh, func() {
				edit(in.Name, func(x *Instance) { x.Look, x.Cover = x.Look+1, "" })
			}), button("pickcover", "Choose picture", plain, md.ImageImage, func() { go pickCover(in) })))),
		group(ramSlider("ram", in.RAM, func(v int) { edit(in.Name, func(x *Instance) { x.RAM = v }) }),
			labelled("Extra Java arguments", field(argsEd, "Leave empty unless you know you need them", nil, func() {
				v := strings.TrimSpace(argsEd.Text())
				edit(in.Name, func(x *Instance) { x.Args = v })
			}, nil))),
	}
	if in.Loader != "" {
		ws = append(ws, group(spread(col(3, txt(loadName[in.Loader]+" version", 14, fg, font.SemiBold, 1), note2("Applied the next time you press Play.")),
			pinChoice("pin", in.Loader, in.Version, in.Pin, func(p string) { edit(in.Name, func(x *Instance) { x.Pin = p }) }))))
	}
	ws = append(ws, group(labelled("Server", field(serverEd, "play.example.net", md.ActionDNS, func() {
		v := strings.TrimSpace(serverEd.Text())
		if v == "" || hostOK.MatchString(v) {
			edit(in.Name, func(x *Instance) { x.Server = v })
		}
	}, nil)), note2("Its status shows on Home, and it's added to the game's multiplayer list when you press Play.")),
		group(spread(col(3, txt("Delete this instance", 14, fg, font.SemiBold, 1), note2("Moves it to Rex's trash folder.")),
			button("deleteinst", "Delete", danger, md.ActionDelete, func() { show("modal", "delete") }))))
	return longList("inst", len(ws), 28, 14, func(i int) W { return atMost(720, ws[i]) })
}

func pickCover(in Instance) {
	ps := pickFiles("Pictures", "*.png;*.jpg;*.jpeg;*.webp;*.gif", false)
	if len(ps) == 0 {
		return
	}
	name := fmt.Sprintf("rex-cover-%d", time.Now().Unix())
	if err := copyFile(ps[0], filepath.Join(gameDir(in), name)); err != nil {
		note("error", err.Error())
		return
	}
	if strings.HasPrefix(in.Cover, "rex-cover-") {
		os.Remove(filepath.Join(gameDir(in), in.Cover))
	}
	edit(in.Name, func(x *Instance) { x.Cover = name })
	redraw()
}
