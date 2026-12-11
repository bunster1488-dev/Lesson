#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <string.h>

void lesson_ocr_normalize(const int32_t *pixels, float *output, size_t length);
void lesson_ocr_project_ink(const uint8_t *red, const uint8_t *background, uint8_t *ink,
                           int32_t *columns, size_t length, size_t width);
bool lesson_timetable_buckets(const int32_t *schedule, size_t length, int32_t *output, size_t capacity);
int32_t lesson_ocr_ink_regions(const uint8_t *red, const uint8_t *background, size_t length,
                               int32_t *columns, size_t width, int32_t *output, size_t capacity, size_t gap);

JNIEXPORT jint JNICALL Java_app_lesson_diary_NativeDiaryPixels_inkRegionsNative(
        JNIEnv *env, jobject receiver, jbyteArray red, jbyteArray background,
        jintArray columns, jintArray output, jint gap) {
    (void) receiver;
    if (red == NULL || background == NULL || columns == NULL || output == NULL || gap < 9 ||
        (*env)->IsSameObject(env, columns, output)) return -1;
    const jsize length = (*env)->GetArrayLength(env, red);
    const jsize width = (*env)->GetArrayLength(env, columns);
    const jsize capacity = (*env)->GetArrayLength(env, output);
    if (width <= 0 || length <= 0 || length % width != 0 ||
        length != (*env)->GetArrayLength(env, background) ||
        (size_t) capacity != 4 * ((size_t) width / gap + 1) ||
        (size_t) width > PTRDIFF_MAX / sizeof(jint) ||
        (size_t) capacity > PTRDIFF_MAX / sizeof(jint)) return -1;

    jint count = -1;
    jbyte *red_pixels = (*env)->GetByteArrayElements(env, red, NULL);
    if (red_pixels == NULL) return -1;
    jbyte *background_pixels = (*env)->GetByteArrayElements(env, background, NULL);
    jint *column_counts = NULL;
    jint *boxes = NULL;
    if (background_pixels == NULL) goto release_regions;
    column_counts = (*env)->GetIntArrayElements(env, columns, NULL);
    if (column_counts == NULL) goto release_regions;
    boxes = (*env)->GetIntArrayElements(env, output, NULL);
    if (boxes == NULL) goto release_regions;
    count = lesson_ocr_ink_regions((const uint8_t *) red_pixels, (const uint8_t *) background_pixels,
                                   (size_t) length, column_counts, (size_t) width, boxes,
                                   (size_t) capacity, (size_t) gap);

release_regions:
    if (boxes != NULL) (*env)->ReleaseIntArrayElements(env, output, boxes, count >= 0 ? 0 : JNI_ABORT);
    if (column_counts != NULL) (*env)->ReleaseIntArrayElements(env, columns, column_counts, JNI_ABORT);
    if (background_pixels != NULL) (*env)->ReleaseByteArrayElements(env, background, background_pixels, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, red, red_pixels, JNI_ABORT);
    return count;
}

JNIEXPORT jboolean JNICALL Java_app_lesson_data_NativeTimetable_bucketsNative(
        JNIEnv *env, jobject receiver, jintArray schedule, jintArray output) {
    (void) receiver;
    if (schedule == NULL || output == NULL || (*env)->IsSameObject(env, schedule, output)) {
        return JNI_FALSE;
    }
    const jsize length = (*env)->GetArrayLength(env, schedule);
    const jsize capacity = (*env)->GetArrayLength(env, output);
    if (length <= 0 || (size_t) length > (PTRDIFF_MAX / sizeof(jint) - 15) / 2 ||
        (size_t) capacity != 15 + 2 * (size_t) length) return JNI_FALSE;

    jint *packed = (*env)->GetIntArrayElements(env, schedule, NULL);
    if (packed == NULL) return JNI_FALSE;
    jint *results = (*env)->GetIntArrayElements(env, output, NULL);
    if (results == NULL) {
        (*env)->ReleaseIntArrayElements(env, schedule, packed, JNI_ABORT);
        return JNI_FALSE;
    }
    bool valid = lesson_timetable_buckets(packed, (size_t) length, results, (size_t) capacity);
    (*env)->ReleaseIntArrayElements(env, output, results, valid ? 0 : JNI_ABORT);
    (*env)->ReleaseIntArrayElements(env, schedule, packed, JNI_ABORT);
    return valid ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_app_lesson_diary_NativeDiaryPixels_normalizeNative(
        JNIEnv *env, jobject receiver, jintArray pixels, jfloatArray output) {
    (void) receiver;
    if (pixels == NULL || output == NULL) return JNI_FALSE;

    const jsize length = (*env)->GetArrayLength(env, pixels);
    if (length != (*env)->GetArrayLength(env, output) ||
        (size_t) length > PTRDIFF_MAX / sizeof(jint)) return JNI_FALSE;
    if (length == 0) return JNI_TRUE;

    jint *pixel_values = (*env)->GetIntArrayElements(env, pixels, NULL);
    if (pixel_values == NULL) return JNI_FALSE;
    jfloat *output_values = (*env)->GetFloatArrayElements(env, output, NULL);
    if (output_values == NULL) {
        (*env)->ReleaseIntArrayElements(env, pixels, pixel_values, JNI_ABORT);
        return JNI_FALSE;
    }

    lesson_ocr_normalize(pixel_values, output_values, (size_t) length);
    (*env)->ReleaseFloatArrayElements(env, output, output_values, 0);
    (*env)->ReleaseIntArrayElements(env, pixels, pixel_values, JNI_ABORT);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL Java_app_lesson_diary_NativeDiaryPixels_projectInkNative(
        JNIEnv *env, jobject receiver, jbyteArray red, jbyteArray background, jint width,
        jbooleanArray ink, jintArray columns) {
    (void) receiver;
    if (red == NULL || background == NULL || ink == NULL || columns == NULL || width <= 0) {
        return JNI_FALSE;
    }

    const jsize length = (*env)->GetArrayLength(env, red);
    if (length % width != 0 || length != (*env)->GetArrayLength(env, background) ||
        length != (*env)->GetArrayLength(env, ink) || width != (*env)->GetArrayLength(env, columns) ||
        (size_t) length > PTRDIFF_MAX || (size_t) width > PTRDIFF_MAX / sizeof(jint)) {
        return JNI_FALSE;
    }

    jboolean result = JNI_FALSE;
    jbyte *red_values = NULL;
    jbyte *background_values = NULL;
    jboolean *ink_values = NULL;
    jint *column_values = NULL;

    if (length != 0) {
        red_values = (*env)->GetByteArrayElements(env, red, NULL);
        if (red_values == NULL) goto release;
        background_values = (*env)->GetByteArrayElements(env, background, NULL);
        if (background_values == NULL) goto release;
        ink_values = (*env)->GetBooleanArrayElements(env, ink, NULL);
        if (ink_values == NULL) goto release;
    }
    column_values = (*env)->GetIntArrayElements(env, columns, NULL);
    if (column_values == NULL) goto release;

    if (length == 0) {
        memset(column_values, 0, (size_t) width * sizeof(*column_values));
    } else {
        lesson_ocr_project_ink((const uint8_t *) red_values, (const uint8_t *) background_values,
                               ink_values, column_values, (size_t) length, (size_t) width);
    }
    result = JNI_TRUE;

release:
    if (column_values != NULL) (*env)->ReleaseIntArrayElements(env, columns, column_values, 0);
    if (ink_values != NULL) {
        (*env)->ReleaseBooleanArrayElements(env, ink, ink_values, result ? 0 : JNI_ABORT);
    }
    if (background_values != NULL) {
        (*env)->ReleaseByteArrayElements(env, background, background_values, JNI_ABORT);
    }
    if (red_values != NULL) (*env)->ReleaseByteArrayElements(env, red, red_values, JNI_ABORT);
    return result;
}
