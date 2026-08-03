# Device Alive Monitor for Hubitat

Watches a set of devices you pick and sends a notification if any of them stops reporting - no event of any kind - for longer than a threshold you set (default 24 hours).

## What it does

- Uses Hubitat's own per-device "last activity" timestamp, so it works across Zigbee, Z-Wave, LAN, virtual, and any other device type without needing to know which attribute to watch.
- Checks every hour; if a device has been silent past the threshold, it fires a notification once and won't repeat it until the device either recovers or the app rechecks after another full silent period.
- Optional "recovery" notification when a previously-alerting device reports again.
- Shows a live status line per monitored device (last seen, and whether it's currently alerting) right on the settings page.
- Includes a "Send test notification" button to confirm your notification device works without waiting on the threshold.

## What's included

- `apps/device_alive_monitor.groovy` - the whole app, no drivers required.

## Installation

1. In the Hubitat admin UI, go to **Apps Code > New App**, paste in `apps/device_alive_monitor.groovy`, and save.
2. Go to **Apps > Add User App**, select **Device Alive Monitor**.

## Setup

1. **Select devices to watch** - any device on the hub can be picked, regardless of type.
2. **Alert if a device is silent for this many hours** - defaults to 24.
3. **Send the alert to** - pick one or more devices that support Hubitat's Notification capability (e.g. the Hubitat mobile app, Pushover).
4. Optionally enable **Also notify when a device reports again after an alert**.
5. Tap **Send test notification** to confirm delivery, then **Done** to save.

A device that has never reported any activity since being added (or since the hub last rebooted) is given a baseline of "now" when first checked, so it won't be flagged the moment it's selected.

## Notes

- This app has been checked with a local Groovy syntax compiler only; that confirms the code parses, not that it behaves correctly in Hubitat's actual sandbox. It has not yet been tested on a live hub.
