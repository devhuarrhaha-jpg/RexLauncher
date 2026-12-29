package main

import (
	"fmt"
	"image"
	"image/color"
	"net/url"
	"strings"
	"time"

	"gioui.org/f32"
	"gioui.org/font"
	"gioui.org/layout"
	"gioui.org/op/clip"
	"gioui.org/unit"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

func play(in Instance) {
	if isRunning(in.Name) {
		note("info", in.Name+" is already running")
		return
	}
	sound("launch")
	job("play:"+in.Name, "Start "+in.Name, func() error { return checkedLaunch(in) })
}

// playButton knows whether the instance is idle, being prepared or running.
func playButton(id string, in Instance, high, wide unit.Dp) W {
	name, ic := "Play", md.AVPlayArrow
	state := queued("play:" + in.Name)
	switch {
	case isRunning(in.Name):
		name, ic = "Running", md.NavigationCheck
	case state == 2:
		name, ic = "Preparing", nil
	case state == 1:
		name, ic = "Waiting", nil
	}
	return tap(id, func() {
		if state == 0 {
			play(in)
		}
	}, func(gtx C, h float32) D {
		back, front := primary.colors(h)
		if name != "Play" {
			back, front = plain.colors(h)
			back.A = 255
		}
		s := image.Pt(gtx.Dp(wide), gtx.Dp(high))
		round(gtx, back, s, 9)
		gtx.Constraints = layout.Exact(s)
		ws := []W{}
		if ic != nil {
			ws = append(ws, icon(ic, 24, front))
		}
		ws = append(ws, txt(name, 17, front, font.Bold, 1))
		layout.Center.Layout(gtx, func(gtx C) D { return row(6, ws...)(free(gtx)) })
		return D{Size: s}
	})
}

func lastOpened(in Instance) string {
	if in.Last == 0 {
		return "Not played yet"
	}
	return "Played " + ago(time.Unix(in.Last, 0))
}

func hours(sec int64) string {
	if sec < 3600 {
		return fmt.Sprintf("%d min", sec/60)
	}
	return fmt.Sprintf("%dh %02dm", sec/3600, sec/60%60)
}

func hero(in Instance) W {
	return func(gtx C) D {
		s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(300))
		defer crop(gtx, s, 14).Pop()
		cover(gtx, coverOf(in), s)
		shade := rgb(0x0b0c0e)
		gradient(gtx, image.Rectangle{Max: s}, f32.Pt(0, float32(s.Y)), f32.Pt(0, float32(s.Y)*.3), alpha(shade, 170), alpha(shade, 0))
		gradient(gtx, image.Rectangle{Max: s}, f32.Pt(0, float32(s.Y)), f32.Pt(float32(s.X)*.66, float32(s.Y)*.12), alpha(shade, 246), alpha(shade, 0))
		gtx.Constraints = layout.Exact(s)
		layout.SW.Layout(gtx, pad(0, 0, 26, 28, func(gtx C) D {
			gtx = free(gtx)
			sub := []string{"Minecraft " + in.Version, loadName[in.Loader], lastOpened(in)}
			if in.Played >= 60 {
				sub = append(sub, hours(in.Played)+" total")
			}
			return col(16, col(4, txt(in.Name, 40, white, font.Bold, 1), txt(strings.Join(sub, "   "), 14, rgb(0xd5d9de), font.Medium, 1)),
				row(10, playButton("play", in, 48, 150), glassButton("openhero", "Open", func() { show("instance", in.Name) })))(gtx)
		}))
		if in.Server != "" {
			layout.NE.Layout(gtx, pad(18, 18, 0, 0, func(gtx C) D { return serverChip(in.Server)(free(gtx)) }))
		}
		return D{Size: s}
	}
}

// glassButton sits on a picture, so it brings its own dark backing.
func glassButton(id, s string, act func()) W {
	return tap(id, act, func(gtx C, h float32) D {
		gtx.Constraints.Min = image.Pt(gtx.Dp(92), gtx.Dp(48))
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, rgba(0x14161a, uint8(170+50*h)), gtx.Constraints.Min, 9)
			outline(gtx, rgba(0xffffff, uint8(40+40*h)), gtx.Constraints.Min, 9, 1)
			return D{Size: gtx.Constraints.Min}
		}, func(gtx C) D { return layout.Center.Layout(gtx, txt(s, 15, white, font.SemiBold, 1)) })
	})
}

func serverChip(addr string) W {
	st := serverStatus(addr)
	c := red
	if strings.HasPrefix(st, "Online") {
		c = green
	} else if st == "Checking" {
		c = amber
	}
	return func(gtx C) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, rgba(0x0b0c0e, 190), gtx.Constraints.Min, 8)
			return D{Size: gtx.Constraints.Min}
		}, pad(8, 12, 8, 12, row(9, dot(c), txt(addr, 13, white, font.SemiBold, 1), txt(st, 13, rgb(0xc3c8ce), font.Normal, 1))))
	}
}

func dot(c color.NRGBA) W {
	return func(gtx C) D { s := image.Pt(gtx.Dp(8), gtx.Dp(8)); round(gtx, c, s, 4); return D{Size: s} }
}

func instanceCard(in Instance) W {
	return func(gtx C) D {
		var pic int
		d := tap("card"+in.Name, func() { show("instance", in.Name) }, func(gtx C, h float32) D {
			w := gtx.Constraints.Max.X
			pic = w * 9 / 19
			s := image.Pt(w, pic+gtx.Dp(66))
			defer crop(gtx, s, radius).Pop()
			rect(gtx, mix(card, alpha(fg, max(card.A, 60)), h*.07), image.Rectangle{Max: s})
			c := clip.Rect{Max: image.Pt(w, pic)}.Push(gtx.Ops)
			cover(gtx, coverOf(in), image.Pt(w, pic))
			c.Pop()
			at(gtx, 0, pic, func(gtx C) D {
				gtx.Constraints = layout.Exact(image.Pt(w, gtx.Dp(66)))
				return layout.W.Layout(gtx, func(gtx C) D {
					return pad(0, 14, 0, 14, col(2, txt(in.Name, 15, fg, font.SemiBold, 1),
						meta1(loadName[in.Loader]+" "+in.Version+"   "+lastOpened(in))))(free(gtx))
				})
			})
			return D{Size: s}
		})(gtx)
		// The play button is a neighbour of the card, not a child, so a click only reaches one of them.
		b := gtx.Dp(40)
		if k := click("card" + in.Name); k.Hovered() || click("quick"+in.Name).Hovered() || gtx.Focused(click("quick"+in.Name)) {
			at(gtx, d.Size.X-b-gtx.Dp(12), pic-b-gtx.Dp(12), tip("quick"+in.Name, "Play", tap("quick"+in.Name, func() { play(in) }, func(gtx C, h float32) D {
				round(gtx, mix(accent, white, h*.16), image.Pt(b, b), 20)
				at(gtx, (b-gtx.Dp(26))/2, (b-gtx.Dp(26))/2, icon(md.AVPlayArrow, 26, ink))
				return D{Size: image.Pt(b, b)}
			})))
		}
		return d
	}
}

func week() W {
	var days [7]int
	total, most := 0, 1
	mu.Lock()
	for i := range days {
		days[i] = cfg.Days[time.Now().AddDate(0, 0, i-6).Format("2006-01-02")]
		total, most = total+days[i], max(most, days[i])
	}
	mu.Unlock()
	return full(panel(card, 18, col(18, spread(col(2, meta1("Played in the last 7 days"), txt(hours(int64(total)), 28, fg, font.Bold, 1)), gap(0)),
		func(gtx C) D {
			h, w := gtx.Dp(110), gtx.Constraints.Max.X/7
			for i, v := range days {
				top := gtx.Dp(18)
				n := max(gtx.Dp(3), (h-top)*v/most)
				c := mix(accent, bg, .45)
				if i == 6 {
					c = accent
				}
				if v == 0 {
					c = wash(.12, 1)
				}
				at(gtx, i*w+gtx.Dp(5), h-n, func(gtx C) D { round(gtx, c, image.Pt(w-gtx.Dp(10), n), 4); return D{} })
				mid := func(s string, y int, strong bool) {
					g := gtx
					g.Constraints = layout.Exact(image.Pt(w, gtx.Dp(18)))
					c := dim
					if strong {
						c = fg
					}
					at(g, i*w, y, func(gtx C) D { return layout.Center.Layout(gtx, txt(s, 12, c, font.Medium, 1)) })
				}
				if v >= 60 {
					t := fmt.Sprintf("%dm", v/60)
					if v >= 3600 {
						t = fmt.Sprintf("%.1fh", float64(v)/3600)
					}
					mid(t, h-n-top, i == 6)
				}
				mid(time.Now().AddDate(0, 0, i-6).Format("Mon"), h+gtx.Dp(6), i == 6)
			}
			return D{Size: image.Pt(w*7, h+gtx.Dp(24))}
		})))
}

func newsPanel(ns []News, failed bool) W {
	ws := []W{heading("Minecraft updates")}
	if len(ns) == 0 {
		if failed {
			ws = append(ws, note2("Couldn't load the news. Trying again shortly."))
		} else {
			ws = append(ws, bone(0, 52), bone(0, 52), bone(0, 52))
		}
	}
	for i, n := range ns[:min(3, len(ns))] {
		pic := n.Image.URL
		if strings.HasPrefix(pic, "/") {
			pic = "https://launchercontent.mojang.com" + pic
		}
		at, _ := time.Parse(time.RFC3339, n.Date)
		ws = append(ws, tap("news"+itoa(i), func() { openLink("https://minecraft.wiki/w/Java_Edition_" + url.PathEscape(n.Version)) }, func(gtx C, h float32) D {
			return spread(func(gtx C) D {
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(thumb(pic, n.Version, 52, 8)), layout.Rigid(gap(12)),
					layout.Flexed(1, col(1, txt(n.Title, 14, mix(fg, accent, h), font.SemiBold, 1), meta1(ago(at)))))
			}, icon(md.ActionOpenInNew, 16, mix(mix(card, dim, .6), fg, h)))(gtx)
		}))
	}
	return full(panel(card, 18, col(12, ws...)))
}

func packCard(h Hit) W {
	return tap("pack"+h.ID, func() {
		query.Kind = "modpack"
		show("discover", "")
		x := h
		detail = &x
	}, func(gtx C, v float32) D {
		w := gtx.Constraints.Max.X
		pic := w / 2
		s := image.Pt(w, pic+gtx.Dp(108))
		defer crop(gtx, s, radius).Pop()
		rect(gtx, mix(card, alpha(fg, max(card.A, 60)), v*.07), image.Rectangle{Max: s})
		c := clip.Rect{Max: image.Pt(w, pic)}.Push(gtx.Ops)
		if o, ok := remote(h.banner(), 640); ok {
			cover(gtx, o, image.Pt(w, pic))
		} else {
			cover(gtx, art(h.Title), image.Pt(w, pic))
		}
		c.Pop()
		at(gtx, 0, pic, func(gtx C) D {
			gtx.Constraints = layout.Constraints{Max: image.Pt(w, gtx.Dp(108))}
			return pad(12, 14, 0, 14, col(4, txt(h.Title, 15, fg, font.SemiBold, 1), txt(h.Desc, 13, dim, font.Normal, 2), txt(compact(h.Downloads)+" downloads", 12, dim, font.Medium, 1)))(gtx)
		})
		return D{Size: s}
	})
}

func home(gtx C) D {
	all := recent()
	um.Lock()
	ps, ns, failed := packs, news, feedErr
	um.Unlock()
	var ws []W
	if len(all) == 0 {
		ws = append(ws, welcome)
	} else {
		ws = append(ws, hero(all[0]))
		if len(all) > 1 {
			rest := all[1:]
			ws = append(ws, section("Other instances", button("homenew", "New instance", plain, md.ContentAdd, func() { openCreate(0) }), func(gtx C) D {
				return grid(gtx, 230, 16, len(rest), func(i int) W { return instanceCard(rest[i]) })
			}))
		}
	}
	two := []W{week()}
	if !cfg.NoNews {
		two = append(two, newsPanel(ns, failed))
	}
	ws = append(ws, func(gtx C) D {
		return grid(gtx, 380, 16, len(two), func(i int) W { return two[i] })
	})
	if !cfg.NoPacks && (len(ps) > 0 || !failed) {
		ws = append(ws, section("Popular modpacks", button("allpacks", "Browse all", plain, nil, func() { query.Kind = "modpack"; show("discover", ""); search(false) }), func(gtx C) D {
			if len(ps) == 0 {
				return grid(gtx, 230, 16, 4, func(int) W { return bone(0, 220) })
			}
			cols := max(1, (gtx.Constraints.Max.X+gtx.Dp(16))/gtx.Dp(246))
			return grid(gtx, 230, 16, min(len(ps), cols*2), func(i int) W { return packCard(ps[i]) })
		}))
	}
	return pad(24, 0, 0, 0, longList("home", len(ws), 28, 28, func(i int) W { return ws[i] }))(gtx)
}

func section(name string, right, w W) W {
	return col(14, spread(txt(name, 18, fg, font.SemiBold, 1), right), w)
}

func welcome(gtx C) D {
	s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(340))
	defer crop(gtx, s, 14).Pop()
	cover(gtx, art("Rex"), s)
	shade := rgb(0x0b0c0e)
	gradient(gtx, image.Rectangle{Max: s}, f32.Pt(0, float32(s.Y)), f32.Pt(float32(s.X)*.75, float32(s.Y)*.1), alpha(shade, 248), alpha(shade, 0))
	gtx.Constraints = layout.Exact(s)
	layout.SW.Layout(gtx, pad(0, 0, 28, 28, func(gtx C) D {
		gtx = free(gtx)
		return col(18, col(6, txt("Make your first instance", 34, white, font.Bold, 1),
			atMost(460, txt("Each instance is its own Minecraft, with its own version, mods and worlds. Start from scratch or from a modpack.", 15, rgb(0xd5d9de), font.Normal, 3))),
			row(10, button("first", "New instance", primary, md.ContentAdd, func() { openCreate(0) }),
				glassButton2("firstpack", "Browse modpacks", func() { query.Kind = "modpack"; show("discover", ""); search(false) }),
				glassButton2("firstimport", "Import", func() { openCreate(1) })))(gtx)
	}))
	return D{Size: s}
}

func glassButton2(id, s string, act func()) W {
	return tap(id, act, func(gtx C, h float32) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, rgba(0x14161a, uint8(170+50*h)), gtx.Constraints.Min, 8)
			outline(gtx, rgba(0xffffff, uint8(40+40*h)), gtx.Constraints.Min, 8, 1)
			return D{Size: gtx.Constraints.Min}
		}, func(gtx C) D {
			gtx.Constraints.Min.Y = gtx.Dp(control)
			return layout.Center.Layout(gtx, pad(0, 14, 0, 14, txt(s, 14, white, font.SemiBold, 1)))
		})
	})
}
