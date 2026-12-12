// Ponte (JNI) entre o app e a libvmx (decodificador do codec VMX1 usado pelo OMT).
// libvmx: Copyright (c) 2025 Open Media Transport Contributors, licença MIT (openmediatransport.org).
//
// Só decodifica: recebe os bytes comprimidos de um quadro e entrega pixels RGBA (já na ordem do Bitmap do Android).
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <new>

#include "vmxcodec.h"

namespace {

struct Ctx {
    VMX_INSTANCE* inst;
    int width;
    int height;
    uint8_t* buf;   // cópia dos bytes comprimidos + zeros no fim
    size_t cap;
};

// Zeros depois dos dados: o leitor de bits do codec pode espiar alguns bytes além do fim.
const size_t kPad = 1024;
const int kMaxInput = 16 * 1024 * 1024;

inline int previewW(int w) {
    int p = w >> 3;
    if (p & 1) p++;
    return p;
}

inline int previewMaxH(int h) { return h >> 3; }

bool ensure(Ctx* c, size_t need) {
    if (c->cap >= need) return true;
    size_t n = need + need / 4;
    uint8_t* b = static_cast<uint8_t*>(realloc(c->buf, n));
    if (!b) return false;
    c->buf = b;
    c->cap = n;
    return true;
}

// O codec entrega B,G,R,X na memória; o Bitmap do Android quer R,G,B,A. Troca B<->R e fixa alfa = 255.
void bgrxToRgba(uint8_t* base, int w, int h, int strideBytes) {
    for (int y = 0; y < h; y++) {
        uint32_t* p = reinterpret_cast<uint32_t*>(base + static_cast<size_t>(y) * strideBytes);
        for (int x = 0; x < w; x++) {
            uint32_t v = p[x];
            p[x] = 0xFF000000u | ((v & 0xFFu) << 16) | (v & 0x0000FF00u) | ((v >> 16) & 0xFFu);
        }
    }
}

}  // namespace

extern "C" {

// Retorna 0 se não conseguiu.
JNIEXPORT jlong JNICALL
Java_br_com_tfeventos_vmixcut_video_VmxDecoder_nCreate(JNIEnv*, jobject, jint w, jint h, jint colorSpace) {
    if (w < 16 || h < 16 || w > 7680 || h > 4320) return 0;
    VMX_SIZE sz;
    sz.width = w;
    sz.height = h;
    VMX_COLORSPACE cs = VMX_COLORSPACE_UNDEFINED;
    if (colorSpace == 601) cs = VMX_COLORSPACE_BT601;
    else if (colorSpace == 709) cs = VMX_COLORSPACE_BT709;
    VMX_INSTANCE* inst = VMX_Create(sz, VMX_PROFILE_OMT_SQ, cs);
    if (!inst) return 0;
    Ctx* c = new (std::nothrow) Ctx();
    if (!c) {
        VMX_Destroy(inst);
        return 0;
    }
    c->inst = inst;
    c->width = w;
    c->height = h;
    c->buf = nullptr;
    c->cap = 0;
    return static_cast<jlong>(reinterpret_cast<intptr_t>(c));
}

JNIEXPORT void JNICALL
Java_br_com_tfeventos_vmixcut_video_VmxDecoder_nDestroy(JNIEnv*, jobject, jlong handle) {
    Ctx* c = reinterpret_cast<Ctx*>(static_cast<intptr_t>(handle));
    if (!c) return;
    if (c->inst) VMX_Destroy(c->inst);
    free(c->buf);
    delete c;
}

// Códigos: 0 ok | -1 decodificador inválido | -2 argumentos ruins | -3 buffer de saída pequeno
//          -4 sem memória | -5 tamanho de saída não confere | 100+n erro n do codec
JNIEXPORT jint JNICALL
Java_br_com_tfeventos_vmixcut_video_VmxDecoder_nDecode(JNIEnv* env, jobject, jlong handle, jbyteArray data,
                                                      jint off, jint len, jboolean preview, jobject out,
                                                      jint outW, jint outH) {
    Ctx* c = reinterpret_cast<Ctx*>(static_cast<intptr_t>(handle));
    if (!c || !c->inst) return -1;
    if (!data || !out || len <= 0 || off < 0 || len > kMaxInput) return -2;
    if (static_cast<jlong>(off) + len > env->GetArrayLength(data)) return -2;

    uint8_t* dst = static_cast<uint8_t*>(env->GetDirectBufferAddress(out));
    jlong cap = env->GetDirectBufferCapacity(out);
    if (!dst || cap < 0) return -3;

    if (preview) {
        if (outW != previewW(c->width) || outH < 1 || outH > previewMaxH(c->height)) return -5;
    } else {
        if (outW != c->width || outH != c->height) return -5;
    }
    const int stride = outW * 4;
    if (static_cast<jlong>(stride) * outH > cap) return -3;

    if (!ensure(c, static_cast<size_t>(len) + kPad)) return -4;
    env->GetByteArrayRegion(data, off, len, reinterpret_cast<jbyte*>(c->buf));
    memset(c->buf + len, 0, kPad);

    VMX_ERR e = VMX_LoadFrom(c->inst, c->buf, len);
    if (e != VMX_ERR_OK) return 100 + static_cast<int>(e);
    e = preview ? VMX_DecodePreviewBGRX(c->inst, dst, stride) : VMX_DecodeBGRX(c->inst, dst, stride);
    if (e != VMX_ERR_OK) return 100 + static_cast<int>(e);

    bgrxToRgba(dst, outW, outH, stride);
    return 0;
}

}  // extern "C"
