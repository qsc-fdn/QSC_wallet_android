# Bouncy Castle uses reflection for some provider lookups.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# gRPC / protobuf
-keep class io.grpc.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**
-dontwarn javax.annotation.**

# Optional dependencies that grpc-okhttp references but the app does not use.
-dontwarn com.squareup.okhttp.**
-dontwarn javax.naming.**
