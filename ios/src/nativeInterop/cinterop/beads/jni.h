/* The few parts of Java's native interface that Libri's C files call (app/src/main/cpp), over plain memory, so iOS builds
   those files as they are, with no copy of them here. An array is its memory and its length, both the caller's (beads.def).
   No Java stands behind it: nothing collects or moves an array, and an exception is a flag the caller looks at. */
#ifndef LIBRI_BEADS_JNI_H
#define LIBRI_BEADS_JNI_H
#include <stdint.h>
#include <stddef.h>
#include <string.h>

typedef int32_t jint;
typedef int16_t jshort;
typedef int8_t jbyte;
typedef float jfloat;
typedef double jdouble;
typedef uint8_t jboolean;
typedef jint jsize;
typedef void *jobject;
typedef void *jclass;
typedef struct { void *at; jsize length; } LibriArray;
typedef LibriArray *jarray, *jshortArray, *jbyteArray, *jintArray, *jfloatArray;

#define JNIEXPORT static
#define JNICALL
#define JNI_ABORT 2

struct LibriEnv;
typedef const struct LibriEnv *JNIEnv;
struct LibriEnv {
    jsize (*GetArrayLength)(JNIEnv *, jarray);
    void (*GetShortArrayRegion)(JNIEnv *, jshortArray, jsize, jsize, jshort *);
    void (*GetByteArrayRegion)(JNIEnv *, jbyteArray, jsize, jsize, jbyte *);
    void (*GetIntArrayRegion)(JNIEnv *, jintArray, jsize, jsize, jint *);
    void (*SetIntArrayRegion)(JNIEnv *, jintArray, jsize, jsize, const jint *);
    void *(*GetPrimitiveArrayCritical)(JNIEnv *, jarray, jboolean *);
    void (*ReleasePrimitiveArrayCritical)(JNIEnv *, jarray, void *, jint);
    jboolean (*ExceptionCheck)(JNIEnv *);
    jclass (*FindClass)(JNIEnv *, const char *);
    jint (*ThrowNew)(JNIEnv *, jclass, const char *);
};

/* What is wrong on this thread: 1 past an array's end, 2 out of memory. */
static _Thread_local int libri_beads_wrong;

static int libri_within(jarray a, jsize from, jsize n) {
    if (from >= 0 && n >= 0 && n <= a->length - from) return 1;
    libri_beads_wrong = 1;
    return 0;
}
static jsize libri_length(JNIEnv *e, jarray a) { (void)e; return a->length; }
static void libri_get_shorts(JNIEnv *e, jshortArray a, jsize from, jsize n, jshort *to) { (void)e; if (libri_within(a, from, n)) memcpy(to, (jshort *)a->at + from, (size_t)n * sizeof(jshort)); }
static void libri_get_bytes(JNIEnv *e, jbyteArray a, jsize from, jsize n, jbyte *to) { (void)e; if (libri_within(a, from, n)) memcpy(to, (jbyte *)a->at + from, (size_t)n); }
static void libri_get_ints(JNIEnv *e, jintArray a, jsize from, jsize n, jint *to) { (void)e; if (libri_within(a, from, n)) memcpy(to, (jint *)a->at + from, (size_t)n * sizeof(jint)); }
static void libri_set_ints(JNIEnv *e, jintArray a, jsize from, jsize n, const jint *of) { (void)e; if (libri_within(a, from, n)) memcpy((jint *)a->at + from, of, (size_t)n * sizeof(jint)); }
static void *libri_take(JNIEnv *e, jarray a, jboolean *copy) { (void)e; (void)copy; return a->at; }
static void libri_give(JNIEnv *e, jarray a, void *p, jint how) { (void)e; (void)a; (void)p; (void)how; }
static jboolean libri_wrong(JNIEnv *e) { (void)e; return libri_beads_wrong != 0; }
static jclass libri_class(JNIEnv *e, const char *name) { (void)e; (void)name; return 0; }
static jint libri_throw(JNIEnv *e, jclass c, const char *text) { (void)e; (void)c; (void)text; libri_beads_wrong = 2; return 0; }

static const struct LibriEnv libri_env = {
    libri_length, libri_get_shorts, libri_get_bytes, libri_get_ints, libri_set_ints,
    libri_take, libri_give, libri_wrong, libri_class, libri_throw,
};
#endif
