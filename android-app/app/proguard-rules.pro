# Keep JNI bridge class and methods invoked by Rust mcbe_ffi
-keep class com.bedrockeditor.bridge.NativeWorldBridge { *; }
-keep class com.bedrockeditor.root.IWorldBridgeService { *; }
-keep class com.bedrockeditor.root.IWorldBridgeService$* { *; }
