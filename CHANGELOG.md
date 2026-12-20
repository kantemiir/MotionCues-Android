# Changelog

## 1.0.3

- Reduced false motion after braking, added a speed limit and reset stale sensor input on gaps and screen rotation.
- Kept dots closer to the sides when reading. Preview runs on request, only outside a ride.
- Ordered ride events by sensor time and fixed late steps and cancelled starts.
- Added a system sensor fallback. Limited tone gain without changing media volume. Clarified optional permissions.
- See [audit and replay results](AUDIT.md) for limitations and test commands.

## 1.0.0 — first public release

- Small dots along the screen edges over any app, moving with the car's acceleration: braking up, speeding up down, turns sideways.
- New in 1.0: moving dots leave a faint short trail, and the field reaches a bit deeper from the edges while moving.
- Three looks: Dots, Horizon, Marking.
- Strength: Quiet, Normal, Strong or Custom (motion strength, dot size, brightness, depth, trail).
- Auto start when Google activity recognition detects a car ride. Auto stop when you walk away or Google reports the ride ended.
- Quick-settings tile.
- Helpers: Raise the phone reminder, Pauses to look at the road, Breathing pacer (6/min), 100 Hz tone in headphones, Audio letter task.
- Lab (all off by default): true horizon strokes, sound cues in headphones, haptic cues, dimming on a rocking ride, fresh-air reminder, speed flow from GPS.
- Languages: English, Russian.
- No ads, no accounts, no analytics. Nothing leaves the phone.

## 0.x — personal test builds
