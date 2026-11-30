# R8 / ProGuard keep rules for the release build.
# Most libraries we use (Room, Hilt, kotlinx.serialization, WorkManager) ship their own consumer rules,
# so this file should stay small. Add rules only when a release build crashes with ClassNotFound /
# NoSuchMethod, and write a comment explaining why.
#
# Upload app/build/outputs/mapping/release/mapping.txt with each release (CI does) so Play Console
# can de-obfuscate crash stack traces.

# Keep @Serializable navigation routes (type-safe Navigation uses their serializers).
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
}
