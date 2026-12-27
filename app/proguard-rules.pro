# Media3 and AndroidX provide consumer rules. Keep JLayer decoders referenced by the MP2 renderer.
-keep class javazoom.jl.decoder.** { *; }
