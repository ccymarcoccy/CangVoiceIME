# Keep IME service, custom XML-inflated views, activities, and data/model classes
-keep class com.cangvoice.ime.ime.** { *; }
-keep class com.cangvoice.ime.ui.** { *; }
-keep class com.cangvoice.ime.model.** { *; }
-keep class com.cangvoice.ime.data.SettingsBackupManager$* { *; }
-keep class androidx.core.content.FileProvider { *; }

# Keep custom View constructors used by LayoutInflater
-keepclasseswithmembers class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Avoid warnings from optional org.json / Android speech classes
-dontwarn org.json.**

