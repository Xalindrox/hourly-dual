# Hourly Dual

Android app that takes one back photo and one front photo on a schedule (every hour by default, from 5 minutes to once a day) and saves them on the phone:

- `Pictures/Hourly Dual/Back`
- `Pictures/Hourly Dual/Front`

File names look like `back_2027-01-01_08-00-00.jpg`. The two shots in a pair share the same timestamp. The phone opens one camera at a time, so the front photo is a couple of seconds after the back photo.

Photos stay in the phone's Pictures folder. The time and coordinates are printed on each photo and written to its EXIF data. If no fresh position is available, one up to two hours old is used and marked "as of"; otherwise the photo says "Location unavailable". Anyone you send a photo to can see where it was taken. The app has no internet permission. The phone's own photo backup (Google Photos and the like) can still upload that folder if that backup is turned on.

While scheduled photos are on, a small service and its notification stay up. Android only allows background camera use from a service that was started while the app was open. The camera itself is open only for the few seconds of each capture. An alarm-clock icon keeps the hour from being deferred by sleep.

After a reboot, an app update, or if the phone kills the app, Android does not let the service restart by itself. The app posts a notification; tap it to resume.

## Build

The toolchain matches labmon: Android Studio on deskwin, AGP 9.5.3, Gradle 9.9.3.

    ./build_on_deskwin.sh

That writes `hourly-dual.apk`, signed with deskwin's debug key so later builds update in place.

## On the phone

1. Install the APK (Taildrop, or copy it to Download and tap it).
2. Open Hourly Dual and tap **Turn on**.
3. Allow the camera, location ("while using the app" is enough), notifications, exact alarms, and unrestricted battery. Exact alarms and unrestricted battery are what keep the hour from being skipped.
4. **Take photos now** checks both cameras without waiting for the hour.
5. Leave the app installed. Force-stop and aggressive vendor battery savers cancel the alarm until the app is opened again.

Requires Android 10 or newer.
