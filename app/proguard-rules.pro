# Room and AndroidX supply consumer rules.

# Preserve source file and line numbers for readable Play Console crash/ANR reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep Room AutoMigrationSpec implementations instantiated via reflection
-keep class * implements androidx.room.migration.AutoMigrationSpec {
    <init>(...);
}

# Keep enums persisted by name or resolved via valueOf()
-keepclassmembers enum com.devicepulse.app.HardwareTestId {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.devicepulse.app.TestStatus {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.devicepulse.app.Alert {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
