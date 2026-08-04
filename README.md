# Critical Device Monitor for Hubitat

Watches your critical safety/security devices - contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke and CO detectors - plus your internet connection, and alerts you when something needs attention: a device stops reporting entirely, a device's battery runs low, water/smoke/CO is detected, the internet goes down, or a contact/lock/garage door is currently open or unlocked.

## What it does

- **Device selection is capability-scoped, not "any device"** - separate pickers for contact sensors, garage door openers, locks, motion sensors, water/leak sensors, smoke detectors, and carbon monoxide detectors. Each picker only lists devices that actually support that capability.
- **Silence alerts** - uses Hubitat's own per-device "last activity" timestamp, so it works across Zigbee, Z-Wave, LAN, virtual, and any other device type without needing to know which attribute to watch. Alerts once a device has been silent past a threshold you set (default 24 hours). Runs hourly.
- **Battery alerts** - any monitored device that reports a battery level is also checked; alerts once when it drops below a threshold you set (default 35%). Devices without a battery are simply ignored for this check. Runs hourly.
- **Safety alerts (water/smoke/CO)** - instant, event-driven, not polled. The moment a selected water, smoke, or CO device reports a change, it immediately sends a notification and, if configured, speaks a voice alert and turns the alert lights purple - it doesn't wait for the daily digest, and there's no polling interval to pick. An hourly backstop check (piggybacking on the existing hourly silence/battery check) also catches anything already tripped when the app starts, or in the rare case an event was missed. When it clears, a matching notification + voice alert always fires too (not gated behind "Also notify when a device recovers" below, unlike silence/battery recovery), and the lights stand down: revert to a warm white (3000K, 50% level) briefly, then turn off.
- **Internet monitor (optional)** - pings a host of your choice (default 8.8.8.8) on an interval you pick (1/5/10/15/30 minutes). Sends an alert when it goes down, and another when it comes back up - both always fire, independent of the recovery-notification setting used for devices/battery.
- **Daily critical alert (optional)** - at a single time you set (default 9:00 PM), reports everything in one consolidated voice + light alert: any device currently past the silence threshold, any device below a separate, stricter "critically low battery" threshold (default 30%, distinct from the regular 35% battery alert), and a point-in-time snapshot of any contact sensor, lock, or garage door currently open/unlocked. This is a single once-a-day check, not continuous monitoring - nothing about it fires mid-day. Does nothing on days when nothing is wrong.
- **Voice + light alerts** - the lights and speakers used by both the safety alert and the daily digest are configured once and shared between them. Turns chosen color lights purple (`setColor`) and speaks on chosen speakers (`speak`). For the safety alert, lights stand down automatically when the condition clears (see above); for the daily digest, there's no paired recovery moment, so lights just stay purple until changed some other way. Includes a "Test lights + voice now" button (lights only flash purple, standing down isn't part of the test).
- Each alert fires once and won't repeat until it recovers (or the condition happens again after recovering). Optional "recovery" notification when a previously-alerting device reports again or its battery climbs back above threshold. Water/smoke/CO recovery always notifies, regardless of that setting - see Safety alerts above.
- Shows a live status table on the settings page: one shared table across all categories (grouped with a bold divider row per category, sorted alphabetically within each) so the Device/Last Seen/Battery columns always line up rather than drifting between separately-sized tables. Wrapped for mobile-friendly horizontal scrolling. SILENT/LOW flags are computed live at page render, not read from the last scheduled check, so they can't show stale after a device has already recovered. Plus an internet status line if that's enabled.
- Includes a "Send test notification" button to confirm your notification device works without waiting on any threshold.

## What's included

- `apps/critical_device_monitor.groovy` - the whole app, no drivers required.

## Installation

1. In the Hubitat admin UI, go to **Apps Code > New App**, paste in `apps/critical_device_monitor.groovy`, and save.
2. Go to **Apps > Add User App**, select **Critical Device Monitor**.

## Setup

1. **Select devices to watch**, one picker per category (contact, garage door, lock, motion, water, smoke, CO) - only devices with that capability show up.
2. **Alert if a device is silent for this many hours** - defaults to 24.
3. **Alert if a device's battery drops below this percent** - defaults to 35.
4. If you selected any water/smoke/CO devices, the safety alert section explains it's instant - there's nothing to configure there beyond device selection.
5. If you want voice/light alerts (used by the safety alert and/or the daily digest), set **Lights to turn purple** and **Speaker(s) to announce voice alerts**.
6. Optionally turn on **Monitor internet connectivity via ping**, set the host and check interval.
7. Optionally enable the **daily critical alert**: set a time (defaults to 9:00 PM if left blank) and the critical battery percent (default 30).
8. **Send alerts to** - pick one or more devices that support Hubitat's Notification capability (e.g. the Hubitat mobile app, Pushover).
9. Optionally enable **Also notify when a device recovers**.
10. Tap **Send test notification** (and, if configured, **Test lights + voice now**) to confirm delivery, then **Done** to save.

A device that has never reported any activity since being added (or since the hub last rebooted) is given a baseline of "now" when first checked, so it won't be flagged the moment it's selected.

## Notes

- Device silence/battery monitoring, the status table, the voice + purple-light alert (`setColor`/`speak`), and the water/smoke/CO event subscription (both trip and recovery) are all confirmed running on a live hub.
- v1.6.2 fixed a race condition found during live testing: rapid wet/dry (or detected/clear) transitions - sub-second apart in one test - could cause overlapping `safetyEventHandler` runs to lose track of the "already alerted" flag, since it was stored in `state`, which each execution reads as a per-run cached copy and writes back in full at the end. That flag now lives in `atomicState`, which reads/writes storage directly on every access instead.
- v1.6.3 fixed a follow-up issue also found live: the water/smoke/CO recovery message was silently gated behind "Also notify when a device recovers," which defaults off, so a cleared leak/smoke/CO condition never announced anything. It's now unconditional.
- v1.6.4 adds the light stand-down sequence (warm white, then off) on clear - not yet tested live. The daily digest's open/unlocked snapshot has also not been separately tested live yet.
- The internet-check feature uses Hubitat's `hubitat.helper.NetworkUtils.ping()`, which can't be exercised by a local Groovy compiler at all (it's a platform-only class). The field names it reads off the ping result (`packetsReceived`, `packetLoss`) are the commonly documented ones, but this specifically still needs a real-hub check - if internet status always reports DOWN, check the logs for a line like "could not interpret ping result" and adjust the field name in `isHostUp()`.
