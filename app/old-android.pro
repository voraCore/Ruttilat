# Classes that hold a value of a newer Android are left whole. When they are merged with others the value is asked for by its class,
# and a system that does not have the class stops the app: the studio did not open below Android 12.
-keepclassmembers,allowshrinking,allowobfuscation class ** {
    android.media.metrics.** *;
    android.media.AudioRouting$* *;
}
