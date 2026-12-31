# V5.0.9972 — no renaming in the release build (shrinking and optimising stay on): the phone report's code samples
#   named a library frame only as "a.A" (10.7 % of running stacks on 5.0.9969); every frame now carries its own name.
-dontobfuscate

# V5.7.8: Keep V4 Meta-Intelligence data classes (used with reflection)
-keepclassmembers class com.lifecyclebot.v4.meta.** {
    <init>(...);
    <fields>;
}
-keep class com.lifecyclebot.v4.meta.** { *; }
-keep class com.lifecyclebot.engine.quant.QuantMindV2** { *; }


-keep class com.lifecyclebot.** { *; }
-keepclassmembers class com.lifecyclebot.** { *; }
-keep class com.github.mikephil.** { *; }
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-keep class io.github.novacrypto.** { *; }
-keep class com.iwebpp.crypto.** { *; }
-dontwarn com.iwebpp.crypto.**
-keep class org.json.** { *; }

# Keep kotlinx.serialization
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-dontwarn kotlinx.serialization.**

# Keep coroutine internals (needed for crash reports + debugging)
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**

# Keep all data classes (used with reflection in BotBrain + TradeDatabase)
-keepclassmembers class com.lifecyclebot.data.** {
    <init>(...);
    <fields>;
}

# Keep BootReceiver and BotService for manifest references
-keep class com.lifecyclebot.engine.BootReceiver { *; }
-keep class com.lifecyclebot.engine.BotService { *; }

# Keep ScalingMode enum values (accessed by name in logs)
-keep enum com.lifecyclebot.engine.ScalingMode$Tier { *; }

# Keep TweetNaCl JitPack dependency
-keep class com.iwebpp.** { *; }

# V5.0.6546 — bitcoinj optional Groovy script integration is not packaged or
# called by AATE; suppress only its absent optional runtime class.
-dontwarn groovy.lang.GroovyShell
