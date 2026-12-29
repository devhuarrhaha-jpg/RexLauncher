package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"gioui.org/font"
	"gioui.org/layout"
	"gioui.org/unit"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

// Ultra Boost is one switch per instance. It adds performance mods, turns on the engine fixes in Rex Client, sets
// the game options that cost frames, and gives Java better flags. Render distance is left alone.

// boostOptions are the options.txt values that cost the most frames for the least picture.
var boostOptions = map[string]string{
	"enableVsync": "false", "maxFps": "260", "renderClouds": "false", "particles": "2",
	"entityShadows": "false", "biomeBlendRadius": "0", "glDebugVerbosity": "0",
}

// hasEngine says whether Rex Client, and with it the engine part, runs in this instance.
func hasEngine(in Instance) bool { return in.Loader == "fabric" && in.Version == clientFor }

func boostFile(in Instance) string { return filepath.Join(gameDir(in), "rex-boost.json") }

// rewrite passes every key of a key-value file to f and writes back what it returns.
func rewrite(path, sep string, f func(k, v string) string) error {
	b, err := os.ReadFile(path)
	if err != nil {
		return err
	}
	lines := strings.Split(string(b), "\n")
	for i, l := range lines {
		end := ""
		if strings.HasSuffix(l, "\r") {
			l, end = l[:len(l)-1], "\r"
		}
		if k, v, ok := strings.Cut(l, sep); ok {
			lines[i] = k + sep + f(k, v) + end
		}
	}
	if err := os.WriteFile(path+".tmp", []byte(strings.Join(lines, "\n")), 0644); err != nil {
		return err
	}
	return os.Rename(path+".tmp", path)
}

// tune applies boostOptions once and remembers what they replaced. Only keys this Minecraft version already
// wrote are touched, so an instance that was never opened gets tuned on a later launch.
func tune(in Instance) error {
	if _, err := os.Stat(boostFile(in)); err == nil {
		return nil
	}
	path := filepath.Join(gameDir(in), "options.txt")
	if _, err := os.Stat(path); err != nil {
		return nil
	}
	was := map[string]string{}
	read, _ := os.ReadFile(path)
	for _, l := range strings.Split(string(read), "\n") {
		k, v, _ := strings.Cut(strings.TrimRight(l, "\r"), ":")
		if want, ok := boostOptions[k]; ok && strings.Trim(v, `"`) != want {
			was[k] = v
		}
	}
	b, _ := json.Marshal(was)
	if err := os.WriteFile(boostFile(in), b, 0644); err != nil {
		return err
	}
	return rewrite(path, ":", func(k, v string) string {
		if _, ok := was[k]; !ok {
			return v
		}
		return like(v, boostOptions[k])
	})
}

// like quotes a value if the one it replaces was quoted.
func like(old, v string) string {
	if strings.HasPrefix(old, `"`) {
		return `"` + v + `"`
	}
	return v
}

// untune puts the old options back, except the ones changed by hand since.
func untune(in Instance) error {
	b, err := os.ReadFile(boostFile(in))
	if err != nil {
		return nil
	}
	was := map[string]string{}
	if err := json.Unmarshal(b, &was); err != nil {
		return err
	}
	err = rewrite(filepath.Join(gameDir(in), "options.txt"), ":", func(k, v string) string {
		if old, ok := was[k]; ok && strings.Trim(v, `"`) == boostOptions[k] {
			return old
		}
		return v
	})
	if err != nil && !os.IsNotExist(err) {
		return err
	}
	return os.Remove(boostFile(in))
}

// engine flips the Ultra Boost module inside Rex Client. It is on by default, so a missing file only matters for off.
func engine(in Instance, on bool) error {
	path := filepath.Join(gameDir(in), "config", "rexclient.properties")
	found := false
	err := rewrite(path, "=", func(k, v string) string {
		if k != "BOOST" {
			return v
		}
		found = true
		return fmt.Sprint(on)
	})
	if found || (on && err != nil && os.IsNotExist(err)) {
		return nil
	}
	if err != nil && !os.IsNotExist(err) {
		return err
	}
	os.MkdirAll(filepath.Dir(path), 0755)
	f, err := os.OpenFile(path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0644)
	if err != nil {
		return err
	}
	defer f.Close()
	_, err = fmt.Fprintf(f, "\nBOOST=%v\n", on)
	return err
}

// boostFlags are extra Java arguments that work on every Java from 8 up.
func boostFlags(in Instance) string {
	if !in.Boost {
		return ""
	}
	s := " -XX:+PerfDisableSharedMem -XX:+ParallelRefProcEnabled"
	if systemRAM() >= in.RAM*3 { // plenty free: claim it once instead of stopping the game to grow
		s += " -Xms" + itoa(in.RAM) + "M"
	}
	return s
}

func ultraBoost(in Instance, on bool) error {
	if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) || !closed(in) {
		return errors.New("close the game first")
	}
	defer rescan(in.Name)
	if !on {
		if err := untune(in); err != nil {
			return err
		}
		if hasEngine(in) {
			if err := engine(in, false); err != nil {
				return err
			}
		}
		edit(in.Name, func(i *Instance) { i.Boost = false })
		say("Ultra Boost is off")
		return nil
	}
	if err := tune(in); err != nil {
		return err
	}
	if hasEngine(in) {
		if err := os.MkdirAll(modsDir(in), 0755); err != nil {
			return err
		}
		installClient(in)
		if err := engine(in, true); err != nil {
			return err
		}
	}
	edit(in.Name, func(i *Instance) { i.Boost = true })
	if in.Loader != "" {
		if err := boost(in); err != nil {
			return fmt.Errorf("boosted, but the extra mods didn't download: %w", err)
		}
	}
	say("Ultra Boost is on")
	return nil
}

func boostButton(in Instance, high unit.Dp) W {
	name, l := "Ultra Boost", accent
	id := "boost:" + in.Name
	switch {
	case queued(id) > 0:
		name = "Boosting"
	case in.Boost:
		name = "Boosted"
	}
	return tap("ultra", func() {
		if queued(id) == 0 {
			show("modal", "boost")
		}
	}, func(gtx C, h float32) D {
		back, front, line := stain(l, .12+.1*h), l, alpha(l, 150)
		if in.Boost {
			back, line = mix(btnc, alpha(fg, max(btnc.A, 60)), h*.1), alpha(l, 0)
		}
		m := opRecord(gtx)
		d := pad(0, 18, 0, 14, func(gtx C) D {
			gtx.Constraints.Min.Y = gtx.Dp(high)
			return layout.Center.Layout(gtx, row(7, icon(md.ImageFlashOn, 21, front), txt(name, 15, mix(front, fg, .35), font.Bold, 1)))
		})(free(gtx))
		c := m.Stop()
		round(gtx, back, d.Size, 9)
		outline(gtx, line, d.Size, 9, 1)
		c.Add(gtx.Ops)
		return d
	})
}

func boostDialog(gtx C) D {
	in := instance(open1)
	line := func(ic []byte, head, sub string) W {
		return func(gtx C) D {
			return layout.Flex{}.Layout(gtx, layout.Rigid(icon(ic, 20, accent)), layout.Rigid(gap(12)), layout.Flexed(1, col(1, txt(head, 14, fg, font.SemiBold, 1), note2(sub))))
		}
	}
	var ws []W
	if hasEngine(in) {
		ws = append(ws, line(md.ImageFlashOn, "Faster engine", "Rex Client cuts wasted graphics work from every frame. This is where most of the FPS comes from, and nothing looks worse."))
	}
	if in.Loader != "" {
		ws = append(ws, line(md.ActionExtension, "Performance mods", "Adds the ones you don't have yet, such as Sodium and Lithium."))
	}
	ws = append(ws,
		line(md.ImageTune, "Game options", "VSync, clouds, entity shadows and biome blending off, no FPS limit, fewer particles. Render distance stays as it is."),
		line(md.HardwareMemory, "Java", "Flags that shorten the small freezes."))
	if !hasEngine(in) {
		ws = append(ws, note2("The faster engine needs a Fabric "+clientFor+" instance. Everything else works here."))
	}
	run := func(on bool, name string) func() {
		return func() {
			modal = ""
			job("boost:"+in.Name, name, func() error { return ultraBoost(in, on) })
		}
	}
	if in.Boost {
		ws = append(ws, note2("Turning it off puts your old options back. The mods stay."))
		return dialog("Ultra Boost is on", col(14, ws...), button("boostoff", "Turn off", danger, nil, run(false, "Turn off Ultra Boost")), button("boostok", "Done", primary, nil, func() { modal = "" }))(gtx)
	}
	return dialog("Ultra Boost "+in.Name, col(14, ws...), closeButton("Not now"), button("boostgo", "Boost it", primary, md.ImageFlashOn, run(true, "Ultra Boost")))(gtx)
}
