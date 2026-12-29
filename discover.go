package main

import (
	"fmt"
	"image"
	"slices"
	"strings"
	"time"

	"gioui.org/font"
	"gioui.org/layout"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

var (
	relAll      bool
	expanded    bool
	searchDelay time.Time
)

func discover(gtx C) D {
	if detail != nil {
		return projectPage(gtx, *detail)
	}
	um.Lock()
	hs, more, bad, busyNow := hits, hitsMore, hitsErr, searching
	um.Unlock()
	in := instance(query.For)
	if query.For != "" && in.Name == "" {
		query.For = ""
	}
	again := func() { lists["hits"] = nil; search(false) }
	names := []string{}
	for _, k := range kinds {
		names = append(names, kindName[k])
	}
	filters := []W{segments("dkind", names, slices.Index(kinds, query.Kind), func(i int) { query.Kind = kinds[i]; again() })}
	right := []W{}
	if query.Kind != "modpack" {
		val := "Any instance"
		if in.Name != "" {
			val = in.Name
		}
		right = append(right, forChoice("for", "For", val, again))
	}
	right = append(right, choice("sort", "", query.Sort, 160, func() (o []option) {
		for _, s := range sorts {
			o = append(o, option{Name: s, On: s == query.Sort, Pick: func() { query.Sort = s; again() }})
		}
		return
	}), choice("source", "", query.Source, 180, func() (o []option) {
		for _, s := range []string{"Modrinth", "CurseForge"} {
			o = append(o, option{Name: s, On: s == query.Source, Pick: func() { query.Source = s; again() }})
		}
		return
	}))
	head := pad(28, 28, 16, 28, col(14, title("Discover"),
		field(searchEd, "Search "+strings.ToLower(kindName[query.Kind]), md.ActionSearch, func() { query.Text = searchEd.Text(); again() }, nil),
		func(gtx C) D { // wrap onto a second line when the window is narrow
			if gtx.Constraints.Max.X < gtx.Dp(860) {
				return col(10, row(8, filters...), row(8, right...))(gtx)
			}
			return spread(row(8, filters...), row(8, right...))(gtx)
		}))
	var list W
	switch {
	case bad != "" && len(hs) == 0:
		act := button("retry", "Try again", plain, md.NavigationRefresh, func() { search(false) })
		if strings.Contains(bad, "key") {
			act = button("addkey", "Open Settings", primary, nil, func() { show("settings", "") })
		}
		list = empty(md.FileCloudOff, "Couldn't search "+query.Source, bad, act)
	case len(hs) == 0 && busyNow:
		list = longList("bones", 8, 28, 8, func(int) W { return bone(0, 88) })
	case len(hs) == 0:
		sub := "Try fewer words."
		if in.Name != "" && query.Kind != "modpack" {
			sub = "Nothing here fits " + in.Name + " (" + loadName[in.Loader] + " " + in.Version + "). Try fewer words or another instance."
		}
		list = empty(md.ActionSearch, "No results", sub, nil)
	default:
		n := len(hs)
		if more {
			n++
		}
		list = longList("hits", n, 28, 8, func(i int) W {
			if i == len(hs) {
				search(true)
				return bone(0, 88)
			}
			return hitRow(hs[i], in)
		})
	}
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx, layout.Rigid(head), layout.Flexed(1, list))
}

// forChoice picks which instance Discover installs into.
func forChoice(id, name, val string, after func()) W {
	return choice(id, name, val, 260, func() []option {
		o := []option{{Name: "Any instance", On: query.For == "", Pick: func() { query.For = ""; after() }}}
		for _, x := range recent() {
			o = append(o, option{Name: x.Name, Note: loadName[x.Loader] + " " + x.Version, On: x.Name == query.For, Pick: func() {
				query.For = x.Name
				go refreshHave(x)
				after()
			}})
		}
		return o
	})
}

// getButton installs, or says why there's nothing to do.
func getButton(id string, h Hit, in Instance) W {
	if h.Kind != "modpack" && in.Name == "" {
		return dropdown(id, -260, false, func(bool) W {
			return button(id, "Install", primary, md.FileFileDownload, func() { flipMenu(id) })
		}, func() (o []option) {
			for _, x := range recent() {
				if h.Kind == "mod" && x.Loader == "" {
					continue
				}
				o = append(o, option{Name: x.Name, Note: loadName[x.Loader] + " " + x.Version, Pick: func() { install(h, x, nil) }})
			}
			return append(o, option{Name: "New instance", Icon: md.ContentAdd, Pick: func() { openCreate(0) }})
		})
	}
	switch queued(installKey(h, in)) {
	case 2:
		return button(id, "Installing", plain, nil, func() {})
	case 1:
		return button(id, "Waiting", plain, nil, func() {})
	}
	um.Lock()
	_, got := have[h.ID]
	got = got && haveFor == in.Name
	um.Unlock()
	if got && h.Kind != "modpack" {
		return button(id, "Installed", ghost, md.NavigationCheck, func() { show("instance", in.Name); itemKind = h.Kind })
	}
	return button(id, "Install", primary, md.FileFileDownload, func() { install(h, in, nil) })
}

func hitRow(h Hit, in Instance) W {
	return func(gtx C) D {
		// Lay the action out first: it is a neighbour of the row, so a click only reaches one of them.
		m := opRecord(gtx)
		bd := getButton("get"+h.ID, h, in)(free(gtx))
		b := m.Stop()
		d := tap("hit"+h.ID, func() {
			x := h
			detail, pageAt, relAll, expanded = &x, time.Now(), false, false
			lists["project"] = nil
		}, func(gtx C, v float32) D {
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			return layout.Background{}.Layout(gtx, func(gtx C) D {
				round(gtx, mix(card, alpha(fg, max(card.A, 60)), v*.07), gtx.Constraints.Min, radius)
				return D{Size: gtx.Constraints.Min}
			}, pad(12, 0, 12, 12, func(gtx C) D {
				all := gtx.Constraints.Max.X
				gtx.Constraints.Max.X -= bd.Size.X + gtx.Dp(32)
				gtx.Constraints.Min.X = 0
				meta := []W{meta1(compact(h.Downloads) + " downloads")}
				if t, err := time.Parse(time.RFC3339, h.Updated); err == nil {
					meta = append(meta, meta1("Updated "+ago(t)))
				}
				for _, t := range h.Tags[:min(2, len(h.Tags))] {
					meta = append(meta, pill(tidy(t), dim))
				}
				d := layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(thumb(h.Icon, h.Title, 64, 10)), layout.Rigid(gap(14)),
					layout.Flexed(1, col(3, row(8, atMost(420, txt(h.Title, 16, fg, font.SemiBold, 1)), meta1("by "+h.Author)),
						txt(h.Desc, 14, mix(dim, fg, .25), font.Normal, 1), row(14, meta...))))
				d.Size.X = all
				return d
			}))
		})(gtx)
		at(gtx, d.Size.X-bd.Size.X-gtx.Dp(14), (d.Size.Y-bd.Size.Y)/2, func(gtx C) D { b.Add(gtx.Ops); return bd })
		return d
	}
}

func tidy(s string) string {
	s = strings.ReplaceAll(s, "-", " ")
	if n := loadName[s]; n != "" {
		return n
	}
	if s == "" {
		return s
	}
	return strings.ToUpper(s[:1]) + s[1:]
}

func projectPage(gtx C, h Hit) D {
	p := projectFor(h)
	in := instance(query.For)
	back := button("back", "Back", ghost, md.NavigationArrowBack, func() { detail, pageAt = nil, time.Now() })
	acts := []W{getButton("getp", h, in)}
	if h.Link != "" {
		acts = append(acts, tip("weblink", "Open in browser", button("weblink", "", plain, md.ActionOpenInNew, func() { openLink(h.Link) })))
	}
	meta := []string{"by " + h.Author, compact(h.Downloads) + " downloads"}
	if p.Follows > 0 {
		meta = append(meta, compact(p.Follows)+" followers")
	}
	ws := []W{func(gtx C) D { return at(gtx, -gtx.Dp(10), 0, back) },
		spread(func(gtx C) D {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(thumb(h.Icon, h.Title, 84, 14)), layout.Rigid(gap(18)),
				layout.Flexed(1, col(4, txt(h.Title, 28, fg, font.Bold, 1), txt(h.Desc, 14, mix(dim, fg, .3), font.Normal, 2), txt(strings.Join(meta, "   "), 13, dim, font.Normal, 1))))
		}, row(8, acts...))}
	if len(p.Pictures) > 0 {
		ws = append(ws, func(gtx C) D {
			n := 3
			s := gtx.Dp(12)
			w := (gtx.Constraints.Max.X - s*(n-1)) / n
			sz := image.Pt(w, w*9/16)
			for i, u := range p.Pictures[:min(n, len(p.Pictures))] {
				at(gtx, i*(w+s), 0, tap("pic"+u, func() { openLink(u) }, func(gtx C, v float32) D {
					defer crop(gtx, sz, radius).Pop()
					rect(gtx, card, image.Rectangle{Max: sz})
					if o, ok := remote(u, 640); ok {
						cover(gtx, o, sz)
					}
					rect(gtx, rgba(0xffffff, uint8(18*v)), image.Rectangle{Max: sz})
					return D{Size: sz}
				}))
			}
			return D{Size: image.Pt(gtx.Constraints.Max.X, sz.Y)}
		})
	}
	ws = append(ws, releaseList(h, p, in))
	if len(p.Body) > 0 {
		ws = append(ws, heading("About"))
		n := len(p.Body)
		if !expanded {
			n = min(n, 12)
		}
		for i, b := range p.Body[:n] {
			switch b.Kind {
			case "h":
				if i == 0 && strings.EqualFold(b.Text, h.Title) {
					continue
				}
				ws = append(ws, atMost(720, txt(b.Text, 16, fg, font.SemiBold, 2)))
			case "li":
				ws = append(ws, atMost(720, func(gtx C) D {
					return layout.Flex{}.Layout(gtx, layout.Rigid(pad(8, 12, 0, 4, func(gtx C) D {
						s := image.Pt(gtx.Dp(5), gtx.Dp(5))
						round(gtx, dim, s, 3)
						return D{Size: s}
					})), layout.Flexed(1, txt(b.Text, 14, mix(dim, fg, .55), font.Normal, 0)))
				}))
			default:
				ws = append(ws, atMost(720, txt(b.Text, 14, mix(dim, fg, .55), font.Normal, 0)))
			}
		}
		if n < len(p.Body) {
			ws = append(ws, func(gtx C) D {
				return button("readmore", "Read more", plain, nil, func() { expanded = true })(free(gtx))
			})
		}
	}
	return pad(20, 0, 0, 0, longList("project", len(ws), 28, 14, func(i int) W { return ws[i] }))(gtx)
}

// releaseList lets you choose exactly which version to install.
func releaseList(h Hit, p *Project, in Instance) W {
	var rs []Release
	hidden := 0
	for _, r := range p.Releases {
		if relAll || r.fits(h.Kind, in) {
			rs = append(rs, r)
		} else {
			hidden++
		}
	}
	const few = 5
	ws := []W{}
	right := gap(0)
	if hidden > 0 || relAll && in.Name != "" && h.Kind != "modpack" {
		right = row(10, meta1("Show versions that don't fit "+in.Name), toggle("relall", relAll, func() { relAll = !relAll }))
	}
	ws = append(ws, spread(heading("Versions"), right))
	switch {
	case !p.Ready:
		ws = append(ws, bone(0, 44), bone(0, 44), bone(0, 44))
	case p.Err != "":
		ws = append(ws, spread(note2(p.Err), button("again", "Try again", plain, nil, func() { um.Lock(); delete(projects, h.ID); um.Unlock() })))
	case len(rs) == 0:
		ws = append(ws, note2("No version fits "+in.Name+" ("+loadName[in.Loader]+" "+in.Version+") yet."))
	}
	n := len(rs)
	all := fades["rel"+h.ID] != nil
	if !all {
		n = min(n, few)
	}
	for _, r := range rs[:n] {
		rel := r
		games := strings.Join(shortGames(r.Games), ", ")
		var ls []string
		for _, l := range r.Loaders {
			if loadName[l] != "" {
				ls = append(ls, loadName[l])
			}
		}
		c := green
		switch r.Channel {
		case "beta":
			c = amber
		case "alpha":
			c = red
		}
		get := button("rel"+r.ID, "Install", plain, nil, func() { install(h, in, &rel) })
		if h.Kind != "modpack" && in.Name == "" {
			id := "relto" + r.ID
			get = dropdown(id, -260, false, func(bool) W { return button(id, "Install", plain, nil, func() { flipMenu(id) }) }, func() (o []option) {
				for _, x := range recent() {
					if rel.fits(h.Kind, x) {
						o = append(o, option{Name: x.Name, Note: loadName[x.Loader] + " " + x.Version, Pick: func() { install(h, x, &rel) }})
					}
				}
				if len(o) == 0 {
					o = append(o, option{Name: "No instance fits this version", Pick: func() {}})
				}
				return
			})
		}
		cell := func(w float32, x W) layout.FlexChild {
			return layout.Flexed(w, func(gtx C) D { gtx.Constraints.Min.X = gtx.Constraints.Max.X; return pad(0, 12, 0, 0, x)(gtx) })
		}
		ws = append(ws, func(gtx C) D {
			d := pad(9, 0, 9, 0, func(gtx C) D {
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx,
					cell(3, row(8, atMost(260, txt(r.Name, 14, fg, font.SemiBold, 1)), pill(r.Channel, c))),
					cell(2.2, meta1(games)), cell(1.4, meta1(strings.Join(ls, ", "))), cell(1.2, meta1(ago(r.Date))),
					cell(1, meta1(compact(r.Downloads))), layout.Rigid(get))
			})(gtx)
			rect(gtx, line, image.Rect(0, d.Size.Y-gtx.Dp(1), gtx.Constraints.Max.X, d.Size.Y))
			return d
		})
	}
	if n < len(rs) {
		ws = append(ws, pad(8, 0, 0, 0, func(gtx C) D {
			return button("morerel", fmt.Sprintf("Show all %d", len(rs)), plain, nil, func() { fades["rel"+h.ID] = &fade{} })(free(gtx))
		}))
	}
	return full(panel(card, 18, col(2, ws...)))
}

// shortGames squeezes a long list of game versions into a couple of entries.
func shortGames(gs []string) []string {
	var out []string
	for _, g := range slices.Backward(gs) {
		if len(out) == 2 {
			return append(out, fmt.Sprintf("+%d", len(gs)-2))
		}
		if !slices.Contains(out, g) {
			out = append(out, g)
		}
	}
	return out
}
