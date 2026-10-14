# Onion Live Check — R8 / ProGuard Regeln
#
# Grundsatz: keine Regel darf Logging-Verhalten oder Reflexion aufweichen.
# Tor selbst wird als eigener Prozess ausgefuehrt (kein JNI-Reflection-Bedarf).

# Compose / Kotlin Stdlib
-dontwarn org.jetbrains.annotations.**
-keepclassmembers class kotlinx.** { *; }

# Kotlin Metadata (fuer Reflection-loses Laden von Tor-Klassen)
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisible*Annotations

# kmp-tor: Ressourcen-Initialisierung und Environment-Setup
-keep class io.matthewnelson.kmp.tor.** { *; }
-dontwarn io.matthewnelson.kmp.tor.**

# kmp-process ermittelt die PID ueber java.lang.management. Diese Klassen gibt
# es auf Android nicht - der Codezweig wird dort nie ausgefuehrt, der Verweis
# existiert aber in der gemeinsamen Implementierung. Ohne diese Regel bricht
# der Release-Build ab, obwohl zur Laufzeit nichts fehlt.
-dontwarn java.lang.management.**
-dontwarn io.matthewnelson.kmp.process.**

# Enum-Values werden in Compose/SavedState referenziert
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable / Serializable
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Keine Logs mit Benutzerdaten im Release-Build
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
}