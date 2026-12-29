package main

import (
	"image"
	"image/color"
	"image/draw"
	_ "image/gif"
	_ "image/jpeg"
	_ "image/png"
	"io"
	"math"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"

	"gioui.org/op/paint"
	_ "golang.org/x/image/webp"
)

type pic struct {
	op   paint.ImageOp
	used time.Time
	keep bool // came from a jar, so it can't be loaded again by name
}

var (
	pics    = map[string]*pic{}      // guarded by um
	asked   = map[string]time.Time{} // when a picture was last requested, guarded by um
	loading = make(chan bool, 8)
	arts    = map[string]paint.ImageOp{} // UI goroutine only
)

func putPic(key string, img image.Image, keep bool) {
	op := paint.NewImageOp(img)
	if b := img.Bounds(); b.Dx() <= 64 { // small icons are usually pixel art
		op.Filter = paint.FilterNearest
	}
	um.Lock()
	defer um.Unlock()
	pics[key] = &pic{op, time.Now(), keep}
	if len(pics) > 500 {
		for k, p := range pics {
			if !p.keep && time.Since(p.used) > time.Minute {
				delete(pics, k)
				delete(asked, k)
			}
		}
	}
}

// remote finds a web picture ("https:...") or a local one ("file:..."), loading it in the background.
func remote(key string, wide int) (paint.ImageOp, bool) {
	if key == "" {
		return paint.ImageOp{}, false
	}
	um.Lock()
	defer um.Unlock()
	if p, ok := pics[key]; ok {
		p.used = time.Now()
		return p.op, true
	}
	if strings.HasPrefix(key, "jar:") || time.Since(asked[key]) < time.Minute {
		return paint.ImageOp{}, false
	}
	asked[key] = time.Now()
	go func() {
		loading <- true
		defer func() { <-loading }()
		var src io.ReadCloser
		if p, ok := strings.CutPrefix(key, "file:"); ok {
			f, err := os.Open(p)
			if err != nil {
				return
			}
			src = f
		} else {
			res, err := http.Get(key)
			if err != nil {
				return
			}
			src = res.Body
		}
		defer src.Close()
		img, _, err := image.Decode(io.LimitReader(src, 40<<20))
		if err != nil {
			return
		}
		putPic(key, shrink(img, wide), false)
		redraw()
	}()
	return paint.ImageOp{}, false
}

// shrink averages a picture down to the given width, so the cache stays small and edges stay clean.
func shrink(src image.Image, w int) image.Image {
	b := src.Bounds()
	if b.Dx() <= w || b.Dy() == 0 {
		return src
	}
	in, ok := src.(*image.NRGBA)
	if !ok {
		in = image.NewNRGBA(image.Rect(0, 0, b.Dx(), b.Dy()))
		draw.Draw(in, in.Rect, src, b.Min, draw.Src)
	}
	h := max(1, b.Dy()*w/b.Dx())
	out := image.NewNRGBA(image.Rect(0, 0, w, h))
	sw, sh := in.Rect.Dx(), in.Rect.Dy()
	for y := range h {
		y0, y1 := y*sh/h, max(y*sh/h+1, (y+1)*sh/h)
		for x := range w {
			x0, x1 := x*sw/w, max(x*sw/w+1, (x+1)*sw/w)
			var r, g, bl, a, n uint32
			for v := y0; v < y1; v++ {
				i := v*in.Stride + x0*4
				for range x1 - x0 {
					p := in.Pix[i : i+4 : i+4]
					k := uint32(p[3])
					r, g, bl, a, n = r+uint32(p[0])*k, g+uint32(p[1])*k, bl+uint32(p[2])*k, a+k, n+1
					i += 4
				}
			}
			if a > 0 {
				o := out.Pix[y*out.Stride+x*4:]
				o[0], o[1], o[2], o[3] = uint8(r/a), uint8(g/a), uint8(bl/a), uint8(a/n)
			}
		}
	}
	return out
}

func coverOf(in Instance) paint.ImageOp {
	if in.Cover != "" {
		if op, ok := remote("file:"+filepath.Join(gameDir(in), filepath.Base(in.Cover)), 1400); ok {
			return op
		}
	}
	return art(in.Name + strings.Repeat("~", in.Look%50))
}

type biome struct {
	top, low, orb, far, mid, near, soil, leaf, trunk uint32
	stars                                            bool
	tree                                             int // 0 none, 1 round, 2 spruce, 3 pillar, 4 cactus
}

var biomes = []biome{
	{0x3f86cf, 0xbfe3f2, 0xfff6d2, 0x8db9c9, 0x5f9a7c, 0x6db04a, 0x6b4a30, 0x3f7d35, 0x4b3524, false, 1}, // plains
	{0x0c1230, 0x3a4a86, 0xe9efff, 0x26346a, 0x1c2c52, 0x2f5a52, 0x2b2a35, 0x1f463f, 0x231d24, true, 2},  // taiga night
	{0x4a2c6b, 0xffa36b, 0xffe3a6, 0xb0617a, 0x7d4468, 0xd8a15a, 0x8f5f3e, 0x5d8a4a, 0x47703a, false, 4}, // desert dusk
	{0x6d9fe0, 0xf6dcec, 0xffffff, 0xb7b4dd, 0x8c94c2, 0x7fb865, 0x745244, 0xf2a7cb, 0x53323a, false, 1}, // cherry grove
	{0x1c0708, 0x7a1f14, 0xff9b3d, 0x4d1312, 0x34100f, 0x8a2f26, 0x3a1615, 0xc23b2a, 0x2a1112, false, 3}, // nether
	{0x07050f, 0x2c1d45, 0xe8d8ff, 0x231738, 0x35264f, 0xd8d59b, 0x9a9767, 0x7d4fa0, 0x4c2f66, true, 3},  // the end
	{0x7fa9c8, 0xeef6fb, 0xffffff, 0xb4cbdc, 0x8fabc2, 0xf3f8fc, 0x7b8a99, 0x3d6a5c, 0x3f342e, false, 2}, // snow
	{0x173a52, 0xf2b880, 0xffe9bd, 0x5b6f82, 0x34566a, 0x3f7a4c, 0x4f3a2b, 0x2c5c3b, 0x33261d, false, 1}, // dawn forest
}

// freshLook finds a cover whose landscape no other instance is using, when there is one.
func freshLook(name string) int {
	used := map[int]bool{}
	for _, x := range instances() {
		used[scenery(x.Name+strings.Repeat("~", x.Look%50))] = true
	}
	for i := range 30 {
		if !used[scenery(name+strings.Repeat("~", i))] {
			return i
		}
	}
	return 0
}

func seedOf(s string) uint32 {
	h := uint32(2166136261)
	for _, c := range s {
		h = (h ^ uint32(c)) * 16777619
	}
	return h ^ h>>13
}

func scenery(s string) int { h := seedOf(s)*1664525 + 1013904223; return int(h>>16) % len(biomes) }

// art paints a pixel landscape that is unique per name.
func art(seed string) paint.ImageOp {
	if a, ok := arts[seed]; ok {
		return a
	}
	h := seedOf(seed)
	rnd := func(n int) int { h = h*1664525 + 1013904223; return int(h>>16) % n }
	const w, t = 320, 150
	b := biomes[rnd(len(biomes))]
	img := image.NewRGBA(image.Rect(0, 0, w, t))
	box := func(c color.NRGBA, x, y, bw, bh int) {
		draw.Draw(img, image.Rect(x, y, x+bw, y+bh), image.NewUniform(c), image.Point{}, draw.Over)
	}
	bayer := [4][4]float32{{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}}
	for y := range t { // dithered sky
		for x := range w {
			v := min(1, float32(y)/105)*9 + bayer[y%4][x%4]/16
			img.Set(x, y, mix(rgb(b.top), rgb(b.low), min(1, float32(int(v))/9)))
		}
	}
	if b.stars {
		for range 90 {
			c := rgb(0xffffff)
			c.A = uint8(90 + rnd(165))
			box(c, rnd(w), rnd(75), 1, 1)
		}
	}
	sx, sy, r := 190+rnd(90), 18+rnd(22), 9+rnd(4)
	glow := rgb(b.orb)
	glow.A = 26
	for _, k := range []int{14, 8, 4} {
		box(glow, sx-r-k, sy-r-k, 2*(r+k), 2*(r+k))
	}
	box(rgb(b.orb), sx-r, sy-r, 2*r, 2*r)
	if !b.stars {
		cloud := rgb(b.orb)
		cloud.A = 70
		for range 5 {
			x, y, l := rnd(w), 12+rnd(45), 24+rnd(34)
			box(cloud, x, y, l, 4)
			box(cloud, x+6, y-4, l-16, 4)
		}
	}
	ridge := func(c color.NRGBA, base, amp float64, step int) {
		p1, p2 := float64(rnd(628))/100, float64(rnd(628))/100
		for x := 0; x < w; x += step {
			f := float64(x) / w
			y := base + amp*(math.Sin(f*9+p1)*.6+math.Sin(f*23+p2)*.4)
			box(c, x, int(y)/2*2, step, t)
		}
	}
	ridge(mix(rgb(b.far), rgb(b.low), .35), 74, 13, 4)
	ridge(rgb(b.far), 86, 10, 4)
	ridge(rgb(b.mid), 100, 8, 4)
	p1, p2 := float64(rnd(628))/100, float64(rnd(628))/100
	ground := func(x int) int {
		f := float64(x) / w
		return int(118+7*(math.Sin(f*7+p1)*.7+math.Sin(f*19+p2)*.3)) / 3 * 3
	}
	dark, light := mix(rgb(b.leaf), rgb(0), .28), mix(rgb(b.leaf), rgb(0xffffff), .14)
	for x := 6 + rnd(14); x < w-6; x += 15 + rnd(30) { // trees stand behind the grass edge
		y, trunk := ground(x), rgb(b.trunk)
		switch b.tree {
		case 1:
			k := 12 + rnd(10)
			box(trunk, x-1, y-k, 3, k+3)
			box(dark, x-9, y-k-9, 19, 12)
			box(rgb(b.leaf), x-9, y-k-9, 16, 9)
			box(rgb(b.leaf), x-6, y-k-15, 13, 6)
			box(light, x-6, y-k-15, 7, 3)
		case 2:
			k := 6 + rnd(6)
			box(trunk, x-1, y-k, 3, k+3)
			for i := range 4 + rnd(3) {
				l := max(3, 19-i*4)
				box(dark, x-l/2, y-k-i*5-5, l, 5)
				box(rgb(b.leaf), x-l/2, y-k-i*5-5, max(1, l*2/3), 3)
			}
		case 3:
			k := 14 + rnd(38)
			box(trunk, x-3, y-k, 7, k+3)
			box(rgb(b.leaf), x-3, y-k, 2, k)
			box(light, x-5, y-k-3, 11, 3)
		case 4:
			k := 8 + rnd(12)
			box(rgb(b.leaf), x-2, y-k, 5, k+3)
			box(rgb(b.trunk), x+1, y-k, 2, k+3)
			box(rgb(b.leaf), x+3, y-k+4, 4, 3)
			box(rgb(b.leaf), x+5, y-k, 2, 5)
		}
	}
	for x := 0; x < w; x += 3 {
		y := ground(x)
		box(rgb(b.soil), x, y, 3, t)
		box(rgb(b.near), x, y, 3, 6+3*rnd(2))
		box(mix(rgb(b.near), rgb(0xffffff), .18), x, y, 3, 2)
		if rnd(3) == 0 {
			box(mix(rgb(b.soil), rgb(0), .2), x, y+12+3*rnd(7), 3, 3)
		}
		if rnd(6) == 0 {
			box(mix(rgb(b.near), rgb(0), .12), x+1, y-2, 1, 2)
		}
	}
	op := paint.NewImageOp(img)
	op.Filter = paint.FilterNearest
	arts[seed] = op
	return op
}
