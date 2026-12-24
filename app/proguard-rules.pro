# Backup/sync files are read and written with kotlinx.serialization; keep the generated serializers
# for our model classes so release builds read the same files as debug builds.
-keepclassmembers @kotlinx.serialization.Serializable class app.fuellog.** {
    *** Companion;
    static ** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.fuellog.**$$serializer { *; }
-keepclassmembers enum app.fuellog.** { *; }

# Readable crash reports from release builds (stack traces map back with mapping.txt).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
