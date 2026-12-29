package main

import (
	"context"
	"errors"
	"fmt"
	"slices"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

// Task is one piece of background work. Tasks run one at a time, in the order they were asked for.
type Task struct {
	Key, Title, Detail string
	Done, Total        int
	Started            time.Time
	ctx                context.Context
	cancel             context.CancelFunc
	run                func() error
}

// Toast is a short message in the corner.
type Toast struct {
	Kind, Text string // Kind is "ok", "error" or "info"
	At         time.Time
}

var (
	tasks    []*Task // guarded by mu, tasks[0] is running
	netBytes atomic.Int64
	toasts   []Toast // guarded by toastMu
	toastMu  sync.Mutex

	errCancelled = errors.New("cancelled")
)

// job queues work. Asking for the same key twice does nothing.
func job(key, title string, f func() error) {
	mu.Lock()
	defer mu.Unlock()
	if slices.ContainsFunc(tasks, func(t *Task) bool { return t.Key == key }) {
		return
	}
	ctx, cancel := context.WithCancel(context.Background())
	tasks = append(tasks, &Task{Key: key, Title: title, ctx: ctx, cancel: cancel, run: f})
	busy = true
	if len(tasks) == 1 {
		go work()
	}
}

func work() {
	for {
		mu.Lock()
		if len(tasks) == 0 {
			busy = false
			mu.Unlock()
			return
		}
		t := tasks[0]
		t.Started = time.Now()
		mu.Unlock()
		err := t.ctx.Err()
		if err == nil {
			err = t.run()
		}
		stopped := t.ctx.Err() != nil
		t.cancel()
		mu.Lock()
		last := t.Detail
		tasks = tasks[1:]
		mu.Unlock()
		switch {
		case stopped && err != nil:
			note("info", "Cancelled: "+t.Title)
		case err != nil:
			note("error", err.Error())
		case last != "" && t.Total == 0:
			note("ok", last)
		}
	}
}

// cancelTask stops the running task or drops a waiting one.
func cancelTask(key string) {
	mu.Lock()
	defer mu.Unlock()
	for i, t := range tasks {
		if t.Key == key {
			t.cancel()
			if i > 0 {
				tasks = slices.Delete(tasks, i, i+1)
			}
			return
		}
	}
}

func taskCtx() context.Context {
	mu.Lock()
	defer mu.Unlock()
	if len(tasks) > 0 {
		return tasks[0].ctx
	}
	return context.Background()
}

// queued reports whether work with this key is waiting (1) or running (2).
func queued(key string) int {
	mu.Lock()
	defer mu.Unlock()
	for i, t := range tasks {
		if t.Key == key {
			if i == 0 {
				return 2
			}
			return 1
		}
	}
	return 0
}

// say updates the running task. The last thing a task says becomes its result message.
func say(s string) {
	if e, ok := strings.CutPrefix(s, "Error: "); ok {
		note("error", e)
		return
	}
	mu.Lock()
	if len(tasks) > 0 {
		tasks[0].Detail, tasks[0].Done, tasks[0].Total = s, 0, 0
		mu.Unlock()
		return
	}
	mu.Unlock()
	note("ok", s)
}

func progress(what string, done, total int) {
	mu.Lock()
	defer mu.Unlock()
	if len(tasks) > 0 {
		tasks[0].Detail, tasks[0].Done, tasks[0].Total = fmt.Sprintf("%s, %d of %d", what, done, total), done, total
	}
}

func note(kind, s string) {
	fmt.Println(kind+":", s)
	toastMu.Lock()
	defer toastMu.Unlock()
	s = friendly(s)
	toasts = slices.DeleteFunc(toasts, func(t Toast) bool { return t.Text == s })
	toasts = append(toasts, Toast{kind, s, time.Now()})
	toasts = toasts[max(0, len(toasts)-4):]
}
