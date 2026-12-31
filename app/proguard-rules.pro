# R8 reachability contract for release builds.
#
# These are not broad application/dependency keeps. They cover the exact Kotlin classes and
# members resolved by the two native libraries and the three github-only reflection entry points.
# JNI/reflection bindings are optimization boundaries: keep this narrow contract intact and let R8
# optimize the remainder of the application.

# Direct JNI entry points. The TinyASR native library exports Java_com_* symbols, so both the
# class name and external method names must remain stable.
-keep class com.trevornk.ramblr.TinyAsrNative { native <methods>; }

# Shared-source reflective lookups: only github contains these classes. Preserve exactly the
# public Kotlin object/companion members read by MainActivity and the github-only Activity name
# read by AdvancedActivity; storefront remains free to remove the whole feature.
-keep class com.trevornk.ramblr.SelfUpdatePrefs {
    public static final com.trevornk.ramblr.SelfUpdatePrefs INSTANCE;
    public boolean isNotifyEnabled(android.content.Context);
}
-keep class com.trevornk.ramblr.SelfUpdateCheckWorker {
    public static final com.trevornk.ramblr.SelfUpdateCheckWorker$Companion Companion;
}
-keep class com.trevornk.ramblr.SelfUpdateCheckWorker$Companion {
    public void schedule(android.content.Context);
}
-keep class com.trevornk.ramblr.SelfUpdateSettingsActivity
