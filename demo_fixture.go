//go:build demo

package main

import (
	"archive/zip"
	"bytes"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"image"
	"image/color"
	"image/png"
	"io"
	"math"
	"net/http"
	"os"
	"strings"
	"time"
)

// Offline stand-in for the real web services, for screenshots and tests only.
type fake struct{}

func pngOf(seed string, w, h int) []byte {
	x := uint32(5)
	for _, c := range seed {
		x = x*33 + uint32(c)
	}
	a, b := color.NRGBA{uint8(x), uint8(x >> 8), uint8(x >> 16), 255}, color.NRGBA{uint8(x >> 20), uint8(x >> 4), uint8(x >> 12), 255}
	img := image.NewNRGBA(image.Rect(0, 0, w, h))
	for i := range w * h {
		px, py := i%w, i/w
		img.SetNRGBA(px, py, mix(a, b, float32(.5+.5*math.Sin(float64(px*7/w+py*5/h)))))
	}
	var o bytes.Buffer
	png.Encode(&o, img)
	return o.Bytes()
}

var demoNames = []string{"Fabulously Optimized", "Cobblemon", "Prominence II", "Better MC", "Sodium", "Iris Shaders", "Lithium", "Mod Menu", "Simply Optimized", "Create", "Distant Horizons", "Entity Culling", "Xaero's Minimap", "Continuity", "Dynamic FPS"}

func packZip(n int) []byte {
	var b bytes.Buffer
	z := zip.NewWriter(&b)
	var fs []M
	for i := range n {
		d := jar(i)
		h := sha1.Sum(d)
		fs = append(fs, M{"path": fmt.Sprintf("mods/demo-%d.jar", i), "hashes": M{"sha1": hex.EncodeToString(h[:])}, "downloads": []string{fmt.Sprintf("https://cdn.demo/jar/%d", i)}})
	}
	w, _ := z.Create("modrinth.index.json")
	json.NewEncoder(w).Encode(M{"name": "Demo Pack", "files": fs, "dependencies": M{"minecraft": "1.21.11", "fabric-loader": "0.18.4"}})
	w, _ = z.Create("overrides/options.txt")
	w.Write([]byte("fov:0.5\n"))
	z.Close()
	return b.Bytes()
}

func jar(i int) []byte {
	n := demoNames[i%len(demoNames)]
	var b bytes.Buffer
	z := zip.NewWriter(&b)
	w, _ := z.Create("fabric.mod.json")
	json.NewEncoder(w).Encode(M{"id": fmt.Sprintf("demo%d", i), "name": n, "version": fmt.Sprintf("1.%d.0", i), "icon": "icon.png", "description": "Demo"})
	w, _ = z.Create("icon.png")
	w.Write(pngOf(n, 64, 64))
	z.Close()
	return b.Bytes()
}

func (fake) RoundTrip(r *http.Request) (*http.Response, error) {
	u, p := r.URL.String(), r.URL.Path
	send := func(b []byte) (*http.Response, error) {
		return &http.Response{StatusCode: 200, Body: io.NopCloser(bytes.NewReader(b)), Header: http.Header{}, Request: r}, nil
	}
	js := func(v any) (*http.Response, error) { b, _ := json.Marshal(v); return send(b) }
	old := func(d int) string { return time.Now().AddDate(0, 0, -d).UTC().Format(time.RFC3339) }
	mv := func(i int, id string) M {
		d := jar(i)
		h := sha1.Sum(d)
		name, link := fmt.Sprintf("demo-%d.jar", i), fmt.Sprintf("https://cdn.demo/jar/%d", i)
		sum := hex.EncodeToString(h[:])
		if strings.HasPrefix(id, "P0") || id == "PACK" {
			d = packZip(40)
			h = sha1.Sum(d)
			name, link, sum = "pack.mrpack", "https://cdn.demo/pack", hex.EncodeToString(h[:])
		}
		return M{"id": fmt.Sprint(id, "v", i), "project_id": id, "version_number": fmt.Sprintf("%d.%d.%d", 14-i/4, i%4, i%3), "version_type": []string{"release", "release", "beta", "release", "alpha"}[i%5],
			"date_published": old(i*17 + 3), "game_versions": []string{"1.21.9", "1.21.10", []string{"1.21.11", "1.21.8"}[i%2]}, "loaders": []string{"fabric", "quilt"}, "downloads": 900000 / (i + 1),
			"files": []M{{"url": link, "filename": name, "primary": true, "hashes": M{"sha1": sum}}}, "dependencies": []M{}}
	}
	time.Sleep(60 * time.Millisecond)
	switch {
	case strings.Contains(p, "version_manifest"):
		vs := []M{}
		for i, v := range []string{"26.4", "26.3", "26.2", "26.1", "1.21.11", "1.21.10", "1.21.9", "1.21.8", "1.21.4", "1.21.1", "1.20.6", "1.20.4", "1.20.1", "1.19.4", "1.19.2", "1.18.2", "1.16.5", "1.12.2", "1.8.9", "1.8"} {
			vs = append(vs, M{"id": v, "type": "release", "releaseTime": old(i*70 + 12)})
		}
		return js(M{"versions": vs})
	case strings.Contains(p, "javaPatchNotes"):
		es := []M{}
		for i, v := range []string{"26.4", "26.3", "26.2"} {
			es = append(es, M{"title": "Minecraft: Java Edition " + v, "version": v, "type": "release", "date": old(i*70 + 12), "image": M{"url": "/n" + v + ".png"}})
		}
		return js(M{"entries": es})
	case p == "/v2/search":
		hs := []M{}
		kind := "mod"
		for _, k := range kinds {
			if strings.Contains(u, "project_type%3A"+k+"%22") {
				kind = k
			}
		}
		for i, n := range demoNames {
			hs = append(hs, M{"project_id": fmt.Sprintf("P%02d", i), "project_type": kind, "title": n, "author": []string{"robotkoer", "jellysquid3", "coderbot"}[i%3], "downloads": 48000000 / (i*i + 1),
				"description": "A friendly description of " + n + ", long enough to show how the card handles a second line of text without breaking.", "icon_url": "https://cdn.demo/icon/" + itoa(i),
				"featured_gallery": "https://cdn.demo/wide/" + itoa(i), "display_categories": []string{"optimization", "fabric", "utility"}, "date_modified": old(i * 9)})
		}
		return js(M{"hits": hs, "total_hits": 15})
	case strings.HasSuffix(p, "/version"):
		id := strings.Split(p, "/")[3]
		vs := []M{}
		for i := range 14 {
			vs = append(vs, mv(i, id))
		}
		return js(vs)
	case strings.HasPrefix(p, "/v2/project/"):
		return js(M{"followers": 21400, "gallery": []M{{"url": "https://cdn.demo/wide/20"}, {"url": "https://cdn.demo/wide/21"}, {"url": "https://cdn.demo/wide/22"}, {"url": "https://cdn.demo/wide/23"}},
			"body": "# Fast\n\nA **simple** pack with [links](https://x.y) and\nwrapped lines.\n\n![img](a.png)\n\n## Features\n- Better *frame rates*\n- Faster loading\n- Works on servers\n\n<center><h2>More</h2></center><p>HTML paragraph &amp; entities.</p>\n\nLast words."})
	case strings.HasSuffix(p, "/version_files/update"):
		var q struct{ Hashes []string }
		json.NewDecoder(r.Body).Decode(&q)
		o := M{}
		for i, h := range q.Hashes {
			if i%4 == 0 {
				o[h] = mv(i%14, "UP"+itoa(i))
			}
		}
		return js(o)
	case strings.HasSuffix(p, "/version_files"):
		return js(M{})
	case strings.HasPrefix(p, "/jar/"):
		var i int
		fmt.Sscan(p[5:], &i)
		time.Sleep(time.Duration(300+i*40) * time.Millisecond)
		return send(jar(i))
	case p == "/pack":
		return send(packZip(40))
	case strings.Contains(p, "/versions/loader/"):
		return js([]M{{"loader": M{"version": "0.18.4"}}, {"loader": M{"version": "0.18.3"}}, {"loader": M{"version": "0.17.3"}}})
	case strings.HasPrefix(p, "/icon/"):
		return send(pngOf(p, 64, 64))
	case strings.HasPrefix(p, "/wide/") || strings.HasPrefix(p, "/n"):
		return send(pngOf(p, 640, 360))
	}
	return &http.Response{StatusCode: 404, Body: io.NopCloser(strings.NewReader("no")), Header: http.Header{}, Request: r}, nil
}

func init() {
	http.DefaultClient.Transport = fake{}
	if os.Getenv("REX_OFFLINE") != "" {
		http.DefaultClient.Transport = nil
	}
}
