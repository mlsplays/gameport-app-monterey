# The setprop command needs quotes for values with dots/spaces
# Try these formats:

# Format 1: quoted value
adb shell setprop debug.oculus.force_gles "com.AnotherAxiom.GorillaTag 1"

# Format 2: separate properties (some systems use this)
adb shell setprop debug.oculus.force_gles 1
adb shell setprop debug.oculus.force_gles_pkg com.AnotherAxiom.GorillaTag

# Format 3: check what properties exist
adb shell getprop | findstr /i force_gles

# Also try the global force_gles (no package)
adb shell setprop debug.oculus.force_gles 1
