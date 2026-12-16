#!/bin/sh
set -eu
igareck_adb="${IGARECK_ADB:-adb}"
"$igareck_adb" devices -l
"$igareck_adb" -d get-state
printf '%s\n' 'In Igareck, open Network module > Activate via USB > Start over USB.' \
    'Wait for Waiting for the USB command, then press Enter.'
read -r igareck_confirmation
igareck_usb_command='content read --uri content://com.igareck.antidpi.usb/start | sh'
if "$igareck_adb" -d shell content call --uri content://com.igareck.antidpi.usb --method usb_mode_retry 2>/dev/null |
    grep -q 'retry_usb_mode=true'; then
    for igareck_usb_try in 1 2 3 4 5 6 7; do
        if "$igareck_adb" -d shell "$igareck_usb_command"; then exit 0; fi
        sleep 2
    done
fi
exec "$igareck_adb" -d shell "$igareck_usb_command"
