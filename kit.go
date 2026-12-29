package main

import (
	"image"
	"image/color"
	"math"
	"strings"
	"time"

	"gioui.org/f32"
	"gioui.org/font"
	"gioui.org/io/event"
	"gioui.org/io/key"
	"gioui.org/io/pointer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/widget/material"
)

type (
	C = layout.Context
	D = layout.Dimensions
	W = layout.Widget
)

// Every size on screen comes from these steps.
const (
	radius  unit.Dp = 10
	control unit.Dp = 36 // height of buttons and fields
)

var (
	clicks  = map[string]*widget.Clickable{}
	lists   = map[string]*widget.List{}
	fades   = map[string]*fade{}
	icons   = map[string]*widget.Icon{}
	menu    string // the open dropdown
	focused = true // the window has keyboard focus
)

type fade struct {
	v    float32
	t    time.Time
	from time.Time
}

// ease moves a value between 0 and 1 over about 140 ms.
func ease(gtx C, id string, up bool) float32 {
	f := fades[id]
	if f == nil {
		f = &fade{t: gtx.Now}
		fades[id] = f
	}
	step := min(float32(gtx.Now.Sub(f.t).Seconds()), .03) * 7
	f.t = gtx.Now
	var target float32
	if up {
		target = 1
	}
	switch {
	case cfg.NoAnim:
		f.v = target
	case f.v < target:
		f.v = min(target, f.v+step)
	default:
		f.v = max(target, f.v-step)
	}
	if f.v != target {
		gtx.Execute(op.InvalidateCmd{})
	}
	return f.v * f.v * (3 - 2*f.v)
}

func icon(data []byte, size unit.Dp, c color.NRGBA) W {
	k := string(data[:min(len(data), 48)]) + itoa(len(data))
	ic := icons[k]
	if ic == nil {
		ic, _ = widget.NewIcon(data)
		icons[k] = ic
	}
	return func(gtx C) D {
		gtx.Constraints = layout.Exact(image.Pt(gtx.Dp(size), gtx.Dp(size)))
		return ic.Layout(gtx, c)
	}
}

func rect(gtx C, c color.NRGBA, r image.Rectangle) { paint.FillShape(gtx.Ops, c, clip.Rect(r).Op()) }

func round(gtx C, c color.NRGBA, s image.Point, r unit.Dp) {
	n := min(gtx.Dp(r), min(s.X, s.Y)/2)
	paint.FillShape(gtx.Ops, c, clip.UniformRRect(image.Rectangle{Max: s}, n).Op(gtx.Ops))
}

func outline(gtx C, c color.NRGBA, s image.Point, r, width unit.Dp) {
	w := float32(gtx.Dp(width))
	in := image.Rectangle{Max: s}.Inset(int(w / 2))
	n := max(0, min(gtx.Dp(r), min(s.X, s.Y)/2)-int(w/2))
	paint.FillShape(gtx.Ops, c, clip.Stroke{Path: clip.UniformRRect(in, n).Path(gtx.Ops), Width: w}.Op())
}

func at(gtx C, x, y int, w W) D {
	defer op.Offset(image.Pt(x, y)).Push(gtx.Ops).Pop()
	return w(gtx)
}

// free removes minimum sizes, for things placed by hand.
func free(gtx C) C { gtx.Constraints.Min = image.Point{}; return gtx }

func txt(s string, size unit.Sp, c color.NRGBA, weight font.Weight, lines int) W {
	return func(gtx C) D {
		l := material.Label(th, size, s)
		l.Color, l.MaxLines, l.Font.Weight = c, lines, weight
		if lines != 1 {
			l.LineHeightScale = 1.3
		}
		return l.Layout(gtx)
	}
}
func body(s string) W    { return txt(s, 14, fg, font.Normal, 0) }
func note2(s string) W   { return txt(s, 13, dim, font.Normal, 0) }
func meta1(s string) W   { return txt(s, 13, dim, font.Normal, 1) }
func heading(s string) W { return txt(s, 17, fg, font.SemiBold, 1) }
func title(s string) W   { return txt(s, 26, fg, font.Bold, 1) }

func mono(s string, size unit.Sp, c color.NRGBA) W {
	return func(gtx C) D {
		l := material.Label(th, size, s)
		l.Color, l.Font.Typeface, l.LineHeightScale = c, "Consolas, Go Mono, monospace", 1.25
		return l.Layout(gtx)
	}
}

func opRecord(gtx C) op.MacroOp { return op.Record(gtx.Ops) }

func gap(n unit.Dp) W { return layout.Spacer{Width: n, Height: n}.Layout }

func stack(axis layout.Axis, space unit.Dp, ws []W) W {
	return func(gtx C) D {
		c := make([]layout.FlexChild, 0, 2*len(ws))
		for i, w := range ws {
			if i > 0 {
				c = append(c, layout.Rigid(gap(space)))
			}
			c = append(c, layout.Rigid(func(gtx C) D {
				if axis == layout.Horizontal {
					gtx.Constraints.Min.Y = 0
				}
				return w(gtx)
			}))
		}
		f := layout.Flex{Axis: axis}
		if axis == layout.Horizontal {
			f.Alignment = layout.Middle
		}
		return f.Layout(gtx, c...)
	}
}
func col(space unit.Dp, ws ...W) W { return stack(layout.Vertical, space, ws) }
func row(space unit.Dp, ws ...W) W { return stack(layout.Horizontal, space, ws) }

// spread puts one widget at each end; the left one gets the room that is left.
func spread(l, r W) W {
	return func(gtx C) D {
		gtx.Constraints.Min.X = gtx.Constraints.Max.X
		return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Flexed(1, func(gtx C) D {
			gtx.Constraints.Min = image.Pt(gtx.Constraints.Max.X, 0)
			d := l(gtx)
			d.Size.X = gtx.Constraints.Max.X
			return d
		}), layout.Rigid(gap(12)), layout.Rigid(func(gtx C) D { return r(free(gtx)) }))
	}
}

func full(w W) W {
	return func(gtx C) D { gtx.Constraints.Min.X = gtx.Constraints.Max.X; return w(gtx) }
}
func width(n unit.Dp, w W) W {
	return func(gtx C) D {
		x := min(gtx.Dp(n), gtx.Constraints.Max.X)
		gtx.Constraints.Min.X, gtx.Constraints.Max.X = x, x
		return w(gtx)
	}
}
func atMost(n unit.Dp, w W) W {
	return func(gtx C) D {
		gtx.Constraints.Max.X = min(gtx.Dp(n), gtx.Constraints.Max.X)
		gtx.Constraints.Min.X = min(gtx.Constraints.Min.X, gtx.Constraints.Max.X)
		return w(gtx)
	}
}
func pad(top, right, bottom, left unit.Dp, w W) W {
	return func(gtx C) D { return layout.Inset{Top: top, Right: right, Bottom: bottom, Left: left}.Layout(gtx, w) }
}

func panel(c color.NRGBA, inset unit.Dp, w W) W {
	return func(gtx C) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, c, gtx.Constraints.Min, radius)
			if cfg.Glass || !dark {
				outline(gtx, line, gtx.Constraints.Min, radius, 1)
			}
			return D{Size: gtx.Constraints.Min}
		}, pad(inset, inset, inset, inset, w))
	}
}

// grid lays cards out in as many columns as fit.
func grid(gtx C, least, space unit.Dp, n int, cell func(i int) W) D {
	s, w := gtx.Dp(space), gtx.Constraints.Max.X
	cols := max(1, (w+s)/(gtx.Dp(least)+s))
	cw := (w - s*(cols-1)) / cols
	y := 0
	for i := 0; i < n; i += cols {
		rowH := 0
		calls := make([]op.CallOp, 0, cols)
		for j := i; j < min(n, i+cols); j++ {
			g := gtx
			g.Constraints = layout.Constraints{Min: image.Pt(cw, 0), Max: image.Pt(cw, 1<<20)}
			m := op.Record(gtx.Ops)
			rowH = max(rowH, cell(j)(g).Size.Y)
			calls = append(calls, m.Stop())
		}
		for j, c := range calls {
			t := op.Offset(image.Pt(j*(cw+s), y)).Push(gtx.Ops)
			c.Add(gtx.Ops)
			t.Pop()
		}
		y += rowH + s
	}
	return D{Size: image.Pt(w, max(0, y-s))}
}

func click(id string) *widget.Clickable {
	if clicks[id] == nil {
		clicks[id] = &widget.Clickable{}
	}
	return clicks[id]
}

// tap makes anything clickable. w gets a hover amount from 0 to 1.
func tap(id string, act func(), w func(gtx C, h float32) D) W {
	k := click(id)
	return func(gtx C) D {
		if k.Clicked(gtx) {
			sound("click")
			act()
			gtx.Execute(op.InvalidateCmd{})
		}
		return k.Layout(gtx, func(gtx C) D {
			pointer.CursorPointer.Add(gtx.Ops)
			h := ease(gtx, id, k.Hovered() || gtx.Focused(k))
			d := w(gtx, h)
			if gtx.Focused(k) && !k.Hovered() && keysUsed {
				outline(gtx, accent, d.Size, radius, 2)
			}
			return d
		})
	}
}

// tip shows a short label under something that only has an icon.
func tip(id, s string, w W) W {
	return func(gtx C) D {
		d := w(gtx)
		k := click(id)
		f := fades[id]
		if f == nil || !k.Hovered() {
			if f != nil {
				f.from = time.Time{}
			}
			return d
		}
		if f.from.IsZero() {
			f.from = gtx.Now
		}
		if wait := 450*time.Millisecond - gtx.Now.Sub(f.from); wait > 0 {
			gtx.Execute(op.InvalidateCmd{At: gtx.Now.Add(wait)})
			return d
		}
		m := op.Record(gtx.Ops)
		g := free(gtx)
		g.Constraints.Max = image.Pt(gtx.Dp(260), gtx.Dp(100))
		in := op.Record(gtx.Ops)
		td := pad(6, 10, 6, 10, txt(s, 12, bg, font.Medium, 1))(g)
		label := in.Stop()
		t := op.Offset(image.Pt((d.Size.X-td.Size.X)/2, d.Size.Y+gtx.Dp(6))).Push(gtx.Ops)
		round(gtx, fg, td.Size, 6)
		label.Add(gtx.Ops)
		t.Pop()
		op.Defer(gtx.Ops, m.Stop())
		return d
	}
}

type look int

const (
	primary look = iota
	plain
	ghost
	danger
)

func (l look) colors(h float32) (back, front color.NRGBA) {
	switch l {
	case primary:
		return mix(accent, white, h*.16), ink
	case plain:
		return mix(btnc, alpha(fg, max(btnc.A, 60)), h*.1), fg
	case danger:
		return stain(red, .16+.1*h), red
	}
	return wash(.1, h), mix(dim, fg, h)
}

func button(id, s string, l look, ic []byte, act func()) W {
	w := tap(id, act, func(gtx C, h float32) D {
		back, front := l.colors(h)
		ws := []W{}
		if ic != nil {
			ws = append(ws, icon(ic, 18, front))
		}
		if s != "" {
			ws = append(ws, txt(s, 14, front, font.SemiBold, 1))
		}
		side := unit.Dp(14)
		if s == "" {
			side = 9
		}
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, back, gtx.Constraints.Min, 8)
			return D{Size: gtx.Constraints.Min}
		}, func(gtx C) D {
			gtx.Constraints.Min.Y = gtx.Dp(control)
			return layout.Center.Layout(gtx, pad(0, side, 0, side, row(7, ws...)))
		})
	})
	return func(gtx C) D { return w(free(gtx)) }
}

func iconButton(id, hint string, ic []byte, act func()) W {
	return tip(id, hint, button(id, "", ghost, ic, act))
}

func toggle(id string, on bool, act func()) W {
	return tap(id, act, func(gtx C, h float32) D {
		s, k := image.Pt(gtx.Dp(38), gtx.Dp(22)), gtx.Dp(16)
		t := ease(gtx, id+"/on", on)
		round(gtx, mix(mix(btnc, alpha(fg, 90), .25+h*.15), accent, t), s, 11)
		x := gtx.Dp(3) + int(t*float32(s.X-k-gtx.Dp(6)))
		at(gtx, x, gtx.Dp(3), func(gtx C) D { round(gtx, mix(white, ink, t), image.Pt(k, k), 8); return D{} })
		return D{Size: s}
	})
}

// well is the sunken colour behind text boxes and lists.
func well() color.NRGBA {
	if cfg.Glass && dark {
		return rgba(0, 110)
	}
	if !dark {
		return white
	}
	return mix(bg, rgb(0), .12)
}

// segments is a row of choices where one is active.
func segments(id string, names []string, active int, pick func(int)) W {
	return func(gtx C) D {
		gtx = free(gtx)
		m := op.Record(gtx.Ops)
		ws := make([]W, len(names))
		for i, n := range names {
			ws[i] = tap(id+n, func() { pick(i) }, func(gtx C, h float32) D {
				on := ease(gtx, id+n+"/on", i == active)
				return layout.Background{}.Layout(gtx, func(gtx C) D {
					round(gtx, wash(.13, on), gtx.Constraints.Min, 6)
					return D{Size: gtx.Constraints.Min}
				}, func(gtx C) D {
					gtx.Constraints.Min.Y = gtx.Dp(control - 6)
					return layout.Center.Layout(gtx, pad(0, 12, 0, 12, txt(n, 13, mix(dim, fg, max(on, h)), font.Medium, 1)))
				})
			})
		}
		d := pad(3, 3, 3, 3, row(2, ws...))(gtx)
		c := m.Stop()
		round(gtx, well(), d.Size, 8)
		outline(gtx, wash(.08, 1), d.Size, 8, 1)
		c.Add(gtx.Ops)
		return d
	}
}

// tabs is the underlined row on an instance page.
func tabs(id string, names []string, counts []int, active int, pick func(int)) W {
	var ws []W
	for i, n := range names {
		ws = append(ws, tap(id+n, func() { pick(i) }, func(gtx C, h float32) D {
			on := ease(gtx, id+n+"/on", i == active)
			label := []W{txt(n, 14, mix(dim, fg, max(on, h)), font.SemiBold, 1)}
			if counts[i] > 0 {
				label = append(label, txt(itoa(counts[i]), 12, dim, font.Medium, 1))
			}
			d := pad(10, 2, 12, 2, row(6, label...))(gtx)
			if on > 0 {
				w := int(float32(d.Size.X) * on)
				rect(gtx, accent, image.Rect((d.Size.X-w)/2, d.Size.Y-gtx.Dp(2), (d.Size.X+w)/2, d.Size.Y))
			}
			return d
		}))
	}
	return func(gtx C) D {
		d := full(row(22, ws...))(gtx)
		rect(gtx, line, image.Rect(0, d.Size.Y-gtx.Dp(1), gtx.Constraints.Max.X, d.Size.Y))
		return d
	}
}

func newEditor() *widget.Editor { return &widget.Editor{SingleLine: true, Submit: true} }

// field is a text box. It reports changes and Enter.
func field(e *widget.Editor, hint string, ic []byte, changed, enter func()) W {
	return func(gtx C) D {
		for {
			ev, ok := e.Update(gtx)
			if !ok {
				break
			}
			switch ev.(type) {
			case widget.ChangeEvent:
				gtx.Execute(op.InvalidateCmd{})
				if changed != nil {
					changed()
				}
			case widget.SubmitEvent:
				if enter != nil {
					enter()
				}
			}
		}
		on := gtx.Focused(e)
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			s := gtx.Constraints.Min
			round(gtx, well(), s, 8)
			if on {
				outline(gtx, accent, s, 8, 1.5)
			} else {
				outline(gtx, wash(.12, 1), s, 8, 1)
			}
			return D{Size: s}
		}, func(gtx C) D {
			gtx.Constraints.Min.X, gtx.Constraints.Min.Y = gtx.Constraints.Max.X, gtx.Dp(control)
			ws := []layout.FlexChild{}
			if ic != nil {
				ws = append(ws, layout.Rigid(icon(ic, 18, dim)), layout.Rigid(gap(8)))
			}
			ws = append(ws, layout.Flexed(1, func(gtx C) D {
				gtx.Constraints.Min.Y = 0
				ed := material.Editor(th, e, hint)
				ed.TextSize, ed.HintColor, ed.SelectionColor = 14, dim, alpha(accent, 90)
				return ed.Layout(gtx)
			}))
			return layout.Inset{Left: 12, Right: 12}.Layout(gtx, func(gtx C) D {
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx, ws...)
			})
		})
	}
}

func labelled(name string, w W) W { return col(7, txt(name, 13, dim, font.Medium, 1), w) }

type option struct {
	Name, Note string
	On         bool
	Bad        bool // red, for deleting
	Icon       []byte
	Pick       func()
}

// dropdown opens a list under (or above) its button. All of them share one open state.
func dropdown(id string, wide unit.Dp, up bool, face func(open bool) W, options func() []option) W {
	return func(gtx C) D {
		d := face(menu == id)(gtx)
		if menu != id {
			return d
		}
		m := op.Record(gtx.Ops)
		far := 1 << 14
		back := op.Offset(image.Pt(-far, -far)).Push(gtx.Ops)
		g := gtx
		g.Constraints = layout.Exact(image.Pt(2*far, 2*far))
		k := click("menuback")
		if k.Clicked(g) {
			menu = ""
		}
		k.Layout(g, func(gtx C) D { return D{Size: gtx.Constraints.Max} })
		back.Pop()

		var ws []W
		for i, o := range options() {
			ws = append(ws, tap(id+"/"+itoa(i), func() { menu = ""; o.Pick() }, func(gtx C, h float32) D {
				gtx.Constraints.Min.X = gtx.Constraints.Max.X
				c := fg
				if o.Bad {
					c = red
				}
				return layout.Background{}.Layout(gtx, func(gtx C) D {
					round(gtx, wash(.1, h), gtx.Constraints.Min, 6)
					return D{Size: gtx.Constraints.Min}
				}, pad(8, 10, 8, 10, func(gtx C) D {
					left := []W{}
					if o.Icon != nil {
						left = append(left, icon(o.Icon, 18, mix(dim, c, .4)))
					}
					left = append(left, txt(o.Name, 14, c, font.Medium, 1))
					right := gap(0)
					if o.On {
						right = icon(icCheck, 18, accent)
					} else if o.Note != "" {
						right = meta1(o.Note)
					}
					return spread(row(10, left...), right)(gtx)
				}))
			}))
		}
		g = free(gtx)
		w := max(gtx.Dp(wide), d.Size.X)
		if wide < 0 {
			w = gtx.Dp(-wide)
		}
		g.Constraints.Max = image.Pt(w, gtx.Dp(320))
		g.Constraints.Min.X = w
		in := op.Record(gtx.Ops)
		pd := pad(6, 6, 6, 6, list2("menu"+id, 0, ws))(g)
		c := in.Stop()
		x, y := 0, d.Size.Y+gtx.Dp(6)
		if wide < 0 { // line up the right edges
			x = d.Size.X - pd.Size.X
		}
		if up {
			y = -pd.Size.Y - gtx.Dp(6)
		}
		t := op.Offset(image.Pt(x, y)).Push(gtx.Ops)
		lift(gtx, pd.Size)
		c.Add(gtx.Ops)
		t.Pop()
		op.Defer(gtx.Ops, m.Stop())
		return d
	}
}

// lift paints a floating panel with a soft shadow.
func lift(gtx C, s image.Point) {
	for i := 5; i > 0; i-- {
		n := gtx.Dp(unit.Dp(i * 3))
		t := op.Offset(image.Pt(-n, -n+gtx.Dp(6))).Push(gtx.Ops)
		round(gtx, rgba(0, 16), s.Add(image.Pt(2*n, 2*n)), radius+unit.Dp(i*3))
		t.Pop()
	}
	c := floated
	c.A = 255
	round(gtx, c, s, radius)
	outline(gtx, mix(floated, fg, .1), s, radius, 1)
}

// choice is the usual dropdown button: label, current value, arrow.
func choice(id, label, value string, wide unit.Dp, options func() []option) W {
	return dropdown(id, wide, false, func(open bool) W {
		return tap(id, func() { flipMenu(id) }, func(gtx C, h float32) D {
			return layout.Background{}.Layout(gtx, func(gtx C) D {
				round(gtx, mix(card, alpha(fg, max(card.A, 60)), .05+h*.08), gtx.Constraints.Min, 8)
				outline(gtx, line, gtx.Constraints.Min, 8, 1)
				return D{Size: gtx.Constraints.Min}
			}, func(gtx C) D {
				gtx.Constraints.Min.Y = gtx.Dp(control)
				ws := []W{}
				if label != "" {
					ws = append(ws, txt(label, 13, dim, font.Normal, 1))
				}
				ws = append(ws, atMost(200, txt(value, 14, fg, font.Medium, 1)))
				if gtx.Constraints.Min.X > 0 {
					return layout.Inset{Left: 12, Right: 6}.Layout(gtx, func(gtx C) D {
						return layout.W.Layout(gtx, spread(row(6, ws...), icon(icDown, 20, dim)))
					})
				}
				return layout.W.Layout(gtx, pad(0, 6, 0, 12, row(6, append(ws, icon(icDown, 20, dim))...)))
			})
		})
	}, options)
}

func flipMenu(id string) {
	if menu == id {
		menu = ""
	} else {
		menu = id
		if l := lists["menu"+id]; l != nil {
			l.Position = layout.Position{BeforeEnd: true}
		}
	}
}

func scrollState(id string) *widget.List {
	if lists[id] == nil {
		lists[id] = &widget.List{List: layout.List{Axis: layout.Vertical}}
	}
	return lists[id]
}

// longList only lays out what is visible. inset keeps content off the scrollbar and window edge.
func longList(id string, n int, inset, space unit.Dp, item func(i int) W) W {
	return func(gtx C) D {
		l := material.List(th, scrollState(id))
		l.AnchorStrategy = material.Overlay
		l.Track.MajorPadding, l.Track.MinorPadding = 4, 3
		l.Indicator.MinorWidth, l.Indicator.CornerRadius, l.Indicator.MajorMinLen = 6, 3, 36
		l.Indicator.Color, l.Indicator.HoverColor = mix(bg, fg, .2), mix(bg, fg, .4)
		return l.Layout(gtx, n, func(gtx C, i int) D {
			b := space
			if i == n-1 {
				b = inset
			}
			return layout.Inset{Left: inset, Right: inset, Bottom: b}.Layout(gtx, item(i))
		})
	}
}

func list2(id string, space unit.Dp, ws []W) W {
	return longList(id, len(ws), 0, space, func(i int) W { return ws[i] })
}

// inDialog scrolls when it has to, with the scrollbar in the dialog's margin instead of over the content.
func inDialog(id string, high, space unit.Dp, ws []W) W {
	return func(gtx C) D {
		w := gtx.Constraints.Max.X
		gtx.Constraints.Max.X += gtx.Dp(16)
		gtx.Constraints.Min = image.Pt(gtx.Constraints.Max.X, 0)
		gtx.Constraints.Max.Y = min(gtx.Constraints.Max.Y, gtx.Dp(high))
		d := longList(id, len(ws), 0, space, func(i int) W { return pad(0, 16, 0, 0, ws[i]) })(gtx)
		d.Size.X = w
		return d
	}
}

func cover(gtx C, o paint.ImageOp, s image.Point) {
	gtx.Constraints = layout.Exact(s)
	widget.Image{Src: o, Fit: widget.Cover, Position: layout.Center}.Layout(gtx)
}

func crop(gtx C, s image.Point, r unit.Dp) clip.Stack {
	return clip.UniformRRect(image.Rectangle{Max: s}, min(gtx.Dp(r), min(s.X, s.Y)/2)).Push(gtx.Ops)
}

// thumb is a square picture: the real icon when there is one, else a letter tile.
func thumb(key, name string, size, r unit.Dp) W {
	return func(gtx C) D {
		s := image.Pt(gtx.Dp(size), gtx.Dp(size))
		defer crop(gtx, s, r).Pop()
		if o, ok := remote(key, 128); ok {
			cover(gtx, o, s)
			return D{Size: s}
		}
		h := uint32(7)
		for _, c := range name {
			h = h*31 + uint32(c)
		}
		b := biomes[h%uint32(len(biomes))]
		rect(gtx, mix(rgb(b.mid), rgb(b.near), .4), image.Rectangle{Max: s})
		letter := "?"
		for _, c := range name {
			letter = strings.ToUpper(string(c))
			break
		}
		g := gtx
		g.Constraints = layout.Exact(s)
		layout.Center.Layout(g, func(gtx C) D { return txt(letter, unit.Sp(float32(size)*.42), white, font.Bold, 1)(free(gtx)) })
		return D{Size: s}
	}
}

func instThumb(in Instance, size, r unit.Dp) W {
	return func(gtx C) D {
		s := image.Pt(gtx.Dp(size), gtx.Dp(size))
		defer crop(gtx, s, r).Pop()
		cover(gtx, coverOf(in), s)
		return D{Size: s}
	}
}

func gradient(gtx C, r image.Rectangle, a, b f32.Point, ca, cb color.NRGBA) {
	defer clip.Rect(r).Push(gtx.Ops).Pop()
	paint.LinearGradientOp{Stop1: a, Color1: ca, Stop2: b, Color2: cb}.Add(gtx.Ops)
	paint.PaintOp{}.Add(gtx.Ops)
}

func pill(s string, c color.NRGBA) W {
	return func(gtx C) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, stain(c, .16), gtx.Constraints.Min, 5)
			return D{Size: gtx.Constraints.Min}
		}, pad(2, 7, 3, 7, txt(s, 12, c, font.Medium, 1)))
	}
}

// bone is a loading placeholder.
func bone(w, h unit.Dp) W {
	return func(gtx C) D {
		s := image.Pt(gtx.Dp(w), gtx.Dp(h))
		if w == 0 {
			s.X = gtx.Constraints.Max.X
		}
		a := float32(.05)
		if !cfg.NoAnim && focused {
			a = float32(.05 + .025*math.Sin(float64(gtx.Now.UnixMilli()%1600)/1600*2*math.Pi))
			gtx.Execute(op.InvalidateCmd{At: gtx.Now.Add(40 * time.Millisecond)})
		}
		round(gtx, wash(a, 1), s, 8)
		return D{Size: s}
	}
}

// slider returns its value while dragging through set.
func slider(id string, val, lo, hi, step int, set func(int)) W {
	return func(gtx C) D {
		f := floats[id]
		if f == nil {
			f = &widget.Float{}
			floats[id] = f
		}
		if !f.Dragging() {
			f.Value = float32(val-lo) / float32(max(1, hi-lo))
		}
		s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(22))
		g := gtx
		g.Constraints = layout.Exact(s)
		pad := gtx.Dp(9)
		if f.Update(g) {
			set(min(hi, lo+int(float32(hi-lo)*f.Value/float32(step)+.5)*step))
		}
		f.Layout(g, layout.Horizontal, 9)
		mid, x := s.Y/2, pad+int(float32(s.X-2*pad)*f.Value)
		t := op.Offset(image.Pt(0, mid-gtx.Dp(2))).Push(gtx.Ops)
		round(gtx, wash(.18, 1), image.Pt(s.X, gtx.Dp(4)), 2)
		round(gtx, accent, image.Pt(x, gtx.Dp(4)), 2)
		t.Pop()
		at(gtx, x-pad, mid-pad, func(gtx C) D { round(gtx, white, image.Pt(2*pad, 2*pad), 9); return D{} })
		at(gtx, x-gtx.Dp(5), mid-gtx.Dp(5), func(gtx C) D { round(gtx, accent, image.Pt(gtx.Dp(10), gtx.Dp(10)), 5); return D{} })
		return D{Size: s}
	}
}

var floats = map[string]*widget.Float{}

func empty(ic []byte, head, sub string, act W) W {
	return func(gtx C) D {
		gtx.Constraints.Min.X = gtx.Constraints.Max.X
		return layout.UniformInset(40).Layout(gtx, func(gtx C) D {
			return layout.N.Layout(gtx, func(gtx C) D {
				gtx = free(gtx)
				gtx.Constraints.Max.X = min(gtx.Constraints.Max.X, gtx.Dp(420))
				ws := []layout.FlexChild{layout.Rigid(icon(ic, 34, dim)), layout.Rigid(gap(12)), layout.Rigid(heading(head)), layout.Rigid(gap(6)),
					layout.Rigid(func(gtx C) D {
						l := material.Label(th, 14, sub)
						l.Color, l.Alignment, l.LineHeightScale = dim, text.Middle, 1.3
						return l.Layout(gtx)
					})}
				if act != nil {
					ws = append(ws, layout.Rigid(gap(18)), layout.Rigid(act))
				}
				return layout.Flex{Axis: layout.Vertical, Alignment: layout.Middle}.Layout(gtx, ws...)
			})
		})
	}
}

// 5x7 pixel lettering for the wordmark, one byte per column.
func wordmark(px unit.Dp, c color.NRGBA) W {
	letters := [][5]byte{{0x7F, 0x09, 0x19, 0x29, 0x46}, {0x7F, 0x49, 0x49, 0x49, 0x41}, {0x63, 0x14, 0x08, 0x14, 0x63}}
	return func(gtx C) D {
		u := gtx.Dp(px)
		for n, l := range letters {
			for x, bits := range l {
				for y := range 7 {
					if bits>>y&1 == 1 {
						p := image.Pt((n*6+x)*u, y*u)
						rect(gtx, c, image.Rectangle{Min: p, Max: p.Add(image.Pt(u, u))})
					}
				}
			}
		}
		return D{Size: image.Pt(17*u, 7*u)}
	}
}

var keysUsed bool // Tab was pressed, so show focus rings

// shortcut reports a window-wide key press.
func shortcut(gtx C, name key.Name, mod key.Modifiers) bool {
	hit := false
	for {
		e, ok := gtx.Event(key.Filter{Name: name, Required: mod})
		if !ok {
			return hit
		}
		if k, ok := e.(key.Event); ok && k.State == key.Press {
			hit = true
		}
	}
}

func tag(gtx C, t event.Tag) { event.Op(gtx.Ops, t) }
