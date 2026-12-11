# Room generates its own consumer rules. Never log user content in production.

# MediaPipe GenAI's generated code references optional build-time annotations.
-dontwarn com.google.auto.value.AutoValue
-dontwarn com.google.auto.value.AutoValue$Builder
-dontwarn com.google.protobuf.Internal$ProtoNonnullApi
-dontwarn com.google.protobuf.Internal$ProtoMethodMayReturnNull
-dontwarn com.google.protobuf.ProtoField
-dontwarn com.google.protobuf.ProtoPresenceBits
-dontwarn com.google.protobuf.ProtoPresenceCheckedField

# The JNI library calls this method on the desugared callback implementation.
-keep interface com.google.mediapipe.tasks.genai.llminference.LlmTaskRunnerDelegate {
    public void onAsyncResponse(byte[]);
}
-keepclassmembers class com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession$$* {
    public void onAsyncResponse(byte[]);
}

# Lite protobuf resolves fields referenced by MediaPipe's generated descriptors.
-keepclassmembers class com.google.mediapipe.tasks.genai.llminference.jni.proto.** extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}

# These methods are resolved by name by the optional Rust OCR library.
-keepclasseswithmembernames class app.lesson.diary.NativeDiaryPixels {
    native <methods>;
}
-keepclasseswithmembernames class app.lesson.data.NativeTimetable {
    native <methods>;
}
