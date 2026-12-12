# The bridge's messages (v14, WO2), kept in both apps that consume this module. kotlinx.serialization
# ships its own rules for the generated serializers; these keep the models themselves, belt and
# braces, as the phone keeps DailyHealthMetrics: a renamed field or a stripped subclass would make
# the phone and the watch stop understanding each other, and only in a minified build.
-keep @kotlinx.serialization.Serializable class cloud.wafflecommons.pixelbrainreader.bridge.** { *; }
-keep class cloud.wafflecommons.pixelbrainreader.bridge.**$$serializer { *; }
-keepclassmembers class cloud.wafflecommons.pixelbrainreader.bridge.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
