//go:build !windows

package main

import "image/color"

func playWav([]byte)                          {}
func inUse(string) bool                       { return false }
func keepWindow(any)                          {}
func tintTitle(color.NRGBA, bool)             {}
func systemRAM() int                          { return 16384 }
func pickFiles(string, string, bool) []string { return nil }
