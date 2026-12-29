package main

import (
	"bytes"
	"encoding/binary"
	"math"
	"time"
)

// All sounds are synthesized here, so there are no audio files to ship.
type tone struct{ freq, at, dur, vol float64 }

var (
	tunes = map[string][]tone{
		"click":  {{880, 0, .028, .16}},
		"page":   {{520, 0, .08, .20}, {780, .05, .10, .18}},
		"ok":     {{523, 0, .18, .35}, {659, .09, .18, .35}, {784, .18, .35, .35}},
		"error":  {{220, 0, .18, .40}, {165, .14, .30, .40}},
		"launch": {{392, 0, .15, .35}, {523, .10, .15, .35}, {659, .20, .15, .35}, {1047, .30, .55, .35}},
		"start":  {{330, 0, .30, .22}, {494, .12, .30, .22}, {659, .24, .50, .22}},
	}
	waves    = map[string][]byte{} // kept alive while Windows plays them
	soundEnd time.Time
)

func wav(notes []tone, gain float64) []byte {
	const rate = 44100
	end := 0.0
	for _, n := range notes {
		end = max(end, n.at+n.dur)
	}
	pcm := make([]float64, int(end*rate)+1)
	for _, n := range notes {
		for i := 0; i < int(n.dur*rate); i++ {
			t := float64(i) / rate
			env := min(1, t/.004) * math.Pow(1-t/n.dur, 2)
			x := 2 * math.Pi * n.freq * t
			pcm[int(n.at*rate)+i] += (math.Sin(x) + .25*math.Sin(2*x)) * env * n.vol * gain
		}
	}
	var b bytes.Buffer
	size := uint32(len(pcm) * 2)
	b.WriteString("RIFF")
	binary.Write(&b, binary.LittleEndian, 36+size)
	b.WriteString("WAVEfmt ")
	binary.Write(&b, binary.LittleEndian, []any{uint32(16), uint16(1), uint16(1), uint32(rate), uint32(rate * 2), uint16(2), uint16(16)})
	b.WriteString("data")
	binary.Write(&b, binary.LittleEndian, size)
	for _, v := range pcm {
		binary.Write(&b, binary.LittleEndian, int16(max(-1, min(1, v))*30000))
	}
	return b.Bytes()
}

// sound must be called from the UI goroutine.
func sound(name string) {
	if cfg.Volume >= 2 || name == "click" && time.Now().Before(soundEnd) {
		return
	}
	gain, key := 1.0, name
	if cfg.Volume == 1 {
		gain, key = .35, name+"q"
	}
	if waves[key] == nil {
		waves[key] = wav(tunes[name], gain)
	}
	if name != "click" {
		soundEnd = time.Now().Add(700 * time.Millisecond)
	}
	playWav(waves[key])
}
