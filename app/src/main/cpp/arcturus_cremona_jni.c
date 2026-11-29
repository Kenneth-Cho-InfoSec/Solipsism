#include <jni.h>
#include <stdint.h>
#include <string.h>

#define main cremona_selftest_main
#include "generated/arcturus_post_tab_core.gen.c"
#undef main

static VStr jstring_to_vstr(JNIEnv *env, jstring s) {
    if (!s) return vstr_from_c("");
    const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
    if (!utf) return vstr_from_c("");
    VStr out = vstr_from_c(utf);
    (*env)->ReleaseStringUTFChars(env, s, utf);
    return out;
}

static jstring vstr_to_jstring_and_free(JNIEnv *env, VStr v) {
    jstring res = (*env)->NewStringUTF(env, v.s ? v.s : "");
    vstr_free(&v);
    return res;
}

JNIEXPORT jint JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeClassifyPeekGesture(
    JNIEnv *env, jclass clazz, jdouble dx_px, jdouble dy_px, jdouble dt_ms, jdouble sheet_h_px
) {
    (void)env;
    (void)clazz;
    return (jint)v_pt__classify__gesture_a4_fn(dx_px, dy_px, dt_ms, sheet_h_px);
}

JNIEXPORT jint JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeClassifyLinkAction(
    JNIEnv *env, jclass clazz, jstring source_host, jstring target_host, jstring target_url, jboolean external_only
) {
    (void)clazz;
    return (jint)v_pt__classify__link_a4_fn(
        jstring_to_vstr(env, source_host),
        jstring_to_vstr(env, target_host),
        jstring_to_vstr(env, target_url),
        external_only ? 1 : 0
    );
}

JNIEXPORT jstring JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeLayoutTrailGraph(
    JNIEnv *env, jclass clazz, jstring serialized
) {
    (void)clazz;
    VStr out = v_pt__layout__trail_a1_fn(jstring_to_vstr(env, serialized));
    return vstr_to_jstring_and_free(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeCollectTrailBranch(
    JNIEnv *env, jclass clazz, jstring serialized, jlong root_tab_id
) {
    (void)clazz;
    VStr out = v_pt__collect__branch_a2_fn(jstring_to_vstr(env, serialized), (int64_t)root_tab_id);
    return vstr_to_jstring_and_free(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeEvaluateWatchpinDiff(
    JNIEnv *env, jclass clazz, jstring prev_text, jstring prev_hash, jstring next_text
) {
    (void)clazz;
    VStr out = v_pt__watchpin__diff_a3_fn(
        jstring_to_vstr(env, prev_text),
        jstring_to_vstr(env, prev_hash),
        jstring_to_vstr(env, next_text)
    );
    return vstr_to_jstring_and_free(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_arcturus_browser_posttab_CremonaPostTabBridge_nativeCrystallizeTrail(
    JNIEnv *env, jclass clazz, jstring trail_title, jstring serialized_entries
) {
    (void)clazz;
    VStr out = v_pt__crystallize_a2_fn(
        jstring_to_vstr(env, trail_title),
        jstring_to_vstr(env, serialized_entries)
    );
    return vstr_to_jstring_and_free(env, out);
}
