---
name: pm-video-review
description: Review a recorded Pale Mirror movement/work sequence using timestamped contact sheets, or prepare a requested gameplay clip. Useful for formation drift and congestion; not a substitute for state/log diagnosis or a mandatory showcase.
---

# Read a bounded gameplay recording

Prefer an existing relevant recording. For new capture follow the project's
client/display/20-FPS rules and capture only the authorized game window. Our
Linux capture path is not Universal Modder's Windows/WASAPI recorder.

```bash
/home/rd/.local/bin/pm-um video probe /absolute/take.mkv
/home/rd/.local/bin/pm-um video contact /absolute/take.mkv /absolute/contact.png --every 1.5 --cols 6
```

Inspect the image, identify the useful time interval, and correlate with actor,
goal, simulation tick and logs. A contact sheet can miss a brief transition;
inspect that interval more densely when it changes the diagnosis. Visual motion
cannot by itself prove authoritative progress, collision or custody correctness.
Upstream's fast FPS-filter path labels sample intervals, not exact frame PTS:
our 0.5-second smoke showed frame time0.2 under label0.0. Use the original video
frame/PTS and correlated logs for exact timing; never derive tick latency from
contact-sheet labels alone.

For an explicitly requested demo, `video compile` can assemble selected clips.
Label acceleration/cuts; retain the raw excerpt for diagnosis. Do not reset a
world just for every take, launch a client for routine editing or create a
showcase as a completion gate. No upload is implied.

Reference: Universal Modder `showcase-video`, pinned in
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
