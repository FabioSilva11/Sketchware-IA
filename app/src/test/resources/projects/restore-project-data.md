# Restore project data: Android acceptance regression

Run on a disposable project in the patched APK, with the requested storage permission.
Use a native Sketchware project, not a 2D, 3D, or Android Studio project. Make an
external backup of the disposable fixture if testing with an existing installation.

## Fixture

1. Create and open a native project. Add a TextView with text `SAVED` to `main.xml`
   and set the main activity orientation to Portrait. Use the editor menu's Save
   command and wait for completion.
2. Change the text to `RECOVERED` and set the main activity orientation to Landscape.
   Do not use Save or the editor's exit dialog.
3. Send the app to the Android Home screen. Wait for the existing background snapshot
   task to finish. Verify that `.sketchware/bak/<project-id>/file` and `view` exist on
   the test fixture before using Android Settings or adb to force-stop the app.
   Save copies of these files if reusing the fixture; don't overwrite any real project.

## Assertions

- **No:** reopen the project from the list and choose **No**. The prompt closes; the
  orientation indicator is Portrait and the TextView is `SAVED`. The editor
  remains usable. Reopening after a test restart may show the prompt again if
  the recovery snapshot still exists; declining is not a request to delete it.
- **Restore:** regenerate the fixture, reopen, and choose **Restore**. The prompt
  closes; the orientation indicator is Landscape and the TextView is
  `RECOVERED`. Save normally, restart, and verify that both changes persisted.
- **Recreation while awaiting consent:** regenerate the fixture. Recreate the editor
  Activity while the prompt is open (for example, use `Activity.recreate()` in
  instrumentation). Rotation alone need not recreate this Activity because of its
  manifest configuration. Verify that the prompt reappears, that **No** still
  selects Portrait and `SAVED`, and that the snapshot was not rewritten merely
  because the dialog was awaiting input. Repeat with **Restore** if available.
- **Exception during recovery:** in a debug-only test, inject a RuntimeException
  from the recovery callback; do not corrupt a user's backup. Verify that
  the prompt stays open, the error is visible, and **Exit** leaves without
  overwriting the snapshot. The low-level recovery parsers can log and swallow
  malformed-data errors; this case covers exceptions that actually reach the
  dialog handler.

This checklist complements headless callback tests; it is not evidence that
the APK or the actual Android touch interaction has already been verified.
