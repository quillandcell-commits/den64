// libden7z: reads .7z archives for the game library, using Igor Pavlov's public-domain
// 7-Zip decoder (third_party/lzma, LZMA SDK 26.06 "C" folder). A separate tiny library so the
// library screen never loads the emulation core.
//
// All functions take a file descriptor the app opened through the Storage Access Framework.
// Reads use pread(), so the fd's own position is untouched; a non-seekable fd (some cloud
// providers hand out pipes) returns ERR_NOT_SEEKABLE and the app retries with a temp copy.
#include <jni.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

extern "C" {
#include "third_party/lzma/7z.h"
#include "third_party/lzma/7zAlloc.h"
#include "third_party/lzma/7zCrc.h"
#include "third_party/lzma/Lzma2Dec.h"
#include "third_party/lzma/LzmaDec.h"
}

namespace {

constexpr int ERR_OPEN = -1;         // not a 7z archive / damaged
constexpr int ERR_INDEX = -2;        // no such entry
constexpr int ERR_DECODE = -3;       // decoding failed (unsupported method, CRC, memory)
constexpr int ERR_TOO_SMALL = -4;    // output buffer smaller than the entry
constexpr int ERR_NOT_SEEKABLE = -5; // fd can't be read at arbitrary offsets

const ISzAlloc kAlloc = {SzAlloc, SzFree};
const ISzAlloc kAllocTemp = {SzAllocTemp, SzFreeTemp};

std::once_flag gCrcOnce;

// ISeekInStream over a file descriptor (vt must stay the first member).
struct FdStream {
    ISeekInStream vt;
    int fd;
    Int64 pos;
    Int64 size;
};

SRes fdRead(ISeekInStreamPtr pp, void* buf, size_t* size) {
    auto* p = reinterpret_cast<FdStream*>(const_cast<ISeekInStream*>(pp));
    if (*size == 0) return SZ_OK;
    ssize_t n;
    do {
        n = pread(p->fd, buf, *size, static_cast<off_t>(p->pos));
    } while (n < 0 && errno == EINTR);
    if (n < 0) { *size = 0; return SZ_ERROR_READ; }
    *size = static_cast<size_t>(n);
    p->pos += n;
    return SZ_OK;
}

SRes fdSeek(ISeekInStreamPtr pp, Int64* pos, ESzSeek origin) {
    auto* p = reinterpret_cast<FdStream*>(const_cast<ISeekInStream*>(pp));
    Int64 base = origin == SZ_SEEK_SET ? 0 : (origin == SZ_SEEK_CUR ? p->pos : p->size);
    Int64 target = base + *pos;
    if (target < 0) return SZ_ERROR_PARAM;
    p->pos = target;
    *pos = target;
    return SZ_OK;
}

class Archive {
public:
    ~Archive() {
        if (opened_) SzArEx_Free(&db_, &kAlloc);
        if (look_.buf) ISzAlloc_Free(&kAlloc, look_.buf);
    }

    // 0 on success, else an ERR_ code.
    int open(int fd) {
        std::call_once(gCrcOnce, [] { CrcGenerateTable(); });
        struct stat st {};
        if (fstat(fd, &st) != 0) return ERR_OPEN;
        Byte probe[k7zSignatureSize];
        if (pread(fd, probe, sizeof(probe), 0) < 0 && errno == ESPIPE) return ERR_NOT_SEEKABLE;
        if (memcmp(probe, k7zSignature, k7zSignatureSize) != 0) return ERR_OPEN;

        in_.vt.Read = fdRead;
        in_.vt.Seek = fdSeek;
        in_.fd = fd;
        in_.pos = 0;
        in_.size = st.st_size;
        LookToRead2_CreateVTable(&look_, False);
        look_.buf = static_cast<Byte*>(ISzAlloc_Alloc(&kAlloc, kInBuf));
        if (!look_.buf) return ERR_DECODE;
        look_.bufSize = kInBuf;
        look_.realStream = &in_.vt;
        LookToRead2_INIT(&look_)
        SzArEx_Init(&db_);
        if (SzArEx_Open(&db_, &look_.vt, &kAlloc, &kAllocTemp) != SZ_OK) return ERR_OPEN;
        opened_ = true;
        return 0;
    }

    UInt32 count() const { return db_.NumFiles; }
    bool isDir(UInt32 i) const { return SzArEx_IsDir(&db_, i); }
    UInt64 size(UInt32 i) const { return SzArEx_GetFileSize(&db_, i); }

    std::string name(UInt32 i) const {
        size_t len = SzArEx_GetFileNameUtf16(&db_, i, nullptr);
        std::vector<UInt16> w(len + 1);
        SzArEx_GetFileNameUtf16(&db_, i, w.data());
        std::string out;
        for (size_t k = 0; k < len && w[k]; k++) {
            uint32_t c = w[k];
            if (c >= 0xD800 && c <= 0xDBFF && k + 1 < len && w[k + 1] >= 0xDC00 && w[k + 1] <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (w[k + 1] - 0xDC00);
                k++;
            }
            if (c < 0x80) out += static_cast<char>(c);
            else if (c < 0x800) { out += static_cast<char>(0xC0 | (c >> 6)); out += static_cast<char>(0x80 | (c & 0x3F)); }
            else if (c < 0x10000) {
                out += static_cast<char>(0xE0 | (c >> 12)); out += static_cast<char>(0x80 | ((c >> 6) & 0x3F));
                out += static_cast<char>(0x80 | (c & 0x3F));
            } else {
                out += static_cast<char>(0xF0 | (c >> 18)); out += static_cast<char>(0x80 | ((c >> 12) & 0x3F));
                out += static_cast<char>(0x80 | ((c >> 6) & 0x3F)); out += static_cast<char>(0x80 | (c & 0x3F));
            }
        }
        return out;
    }

    // Whole entry into out (cap bytes). Returns bytes written or an ERR_ code.
    long extract(UInt32 i, Byte* out, size_t cap) {
        if (i >= db_.NumFiles || isDir(i)) return ERR_INDEX;
        UInt32 block = 0xFFFFFFFF;
        Byte* buf = nullptr;
        size_t bufSize = 0, offset = 0, got = 0;
        SRes r = SzArEx_Extract(&db_, &look_.vt, i, &block, &buf, &bufSize, &offset, &got, &kAlloc, &kAllocTemp);
        long result;
        if (r != SZ_OK) result = ERR_DECODE;
        else if (got > cap) result = ERR_TOO_SMALL;
        else { memcpy(out, buf + offset, got); result = static_cast<long>(got); }
        if (buf) ISzAlloc_Free(&kAlloc, buf);
        return result;
    }

    // First n bytes of an entry. For the usual single-coder LZMA / LZMA2 / Copy archives this
    // decodes only up to the bytes needed (a library scan reads 64 bytes per game); anything
    // else falls back to a full extract.
    long head(UInt32 i, Byte* out, size_t n) {
        if (i >= db_.NumFiles || isDir(i)) return ERR_INDEX;
        UInt64 fileSize = size(i);
        if (n > fileSize) n = static_cast<size_t>(fileSize);
        if (n == 0) return 0;
        UInt32 folder = db_.FileToFolder[i];
        if (folder == static_cast<UInt32>(-1)) return 0;
        long fast = streamHead(i, folder, out, n);
        if (fast >= 0) return fast;
        // Fallback: full decode of the entry.
        std::vector<Byte> all(static_cast<size_t>(fileSize));
        long got = extract(i, all.data(), all.size());
        if (got < 0) return got;
        size_t k = std::min(n, static_cast<size_t>(got));
        memcpy(out, all.data(), k);
        return static_cast<long>(k);
    }

private:
    static constexpr size_t kInBuf = 1 << 16;

    long streamHead(UInt32 i, UInt32 folder, Byte* out, size_t n) {
        const CSzAr& ar = db_.db;
        const Byte* coders = ar.CodersData + ar.FoCodersOffsets[folder];
        CSzData sd{coders, ar.FoCodersOffsets[folder + 1] - ar.FoCodersOffsets[folder]};
        CSzFolder f;
        if (SzGetNextFolderItem(&f, &sd) != SZ_OK) return -1;
        if (f.NumCoders != 1 || f.NumPackStreams != 1) return -1;
        const CSzCoderInfo& c = f.Coders[0];
        const Byte* props = coders + c.PropsOffset;
        UInt64 skip = db_.UnpackPositions[i] - db_.UnpackPositions[db_.FolderToFile[folder]];
        UInt64 packPos = db_.dataPos + ar.PackPositions[ar.FoStartPackStreamIndex[folder]];
        if (LookInStream_SeekTo(&look_.vt, packPos) != SZ_OK) return -1;

        constexpr UInt32 kCopy = 0, kLzma2 = 0x21, kLzma = 0x30101;
        if (c.MethodID == kCopy) {
            if (LookInStream_SeekTo(&look_.vt, packPos + skip) != SZ_OK) return -1;
            return LookInStream_Read(&look_.vt, out, n) == SZ_OK ? static_cast<long>(n) : -1;
        }
        // Decode in chunks, discarding the bytes before this file, until n bytes are out.
        std::vector<Byte> chunk(1 << 16);
        size_t produced = 0;
        auto pump = [&](auto decodeChunk) -> long {
            while (produced < n) {
                const void* inBuf = nullptr;
                size_t inSize = kInBuf;
                if (ILookInStream_Look(&look_.vt, &inBuf, &inSize) != SZ_OK) return -1;
                size_t outLen = chunk.size();
                size_t inLen = inSize;
                ELzmaStatus status;
                if (decodeChunk(chunk.data(), &outLen, static_cast<const Byte*>(inBuf), &inLen, &status) != SZ_OK) return -1;
                ILookInStream_Skip(&look_.vt, inLen);
                // Hand over the part of this chunk that belongs to the file.
                size_t from = 0;
                if (skip > 0) {
                    size_t drop = static_cast<size_t>(std::min<UInt64>(skip, outLen));
                    skip -= drop;
                    from = drop;
                }
                size_t take = std::min(outLen - from, n - produced);
                memcpy(out + produced, chunk.data() + from, take);
                produced += take;
                if (inLen == 0 && outLen == 0) return -1;  // no progress: truncated stream
                if (status == LZMA_STATUS_FINISHED_WITH_MARK && produced < n) return -1;
            }
            return static_cast<long>(produced);
        };
        if (c.MethodID == kLzma) {
            if (c.PropsSize != 5) return -1;
            CLzmaDec dec;
            LzmaDec_CONSTRUCT(&dec)
            if (LzmaDec_Allocate(&dec, props, 5, &kAlloc) != SZ_OK) return -1;
            LzmaDec_Init(&dec);
            long r = pump([&](Byte* o, size_t* ol, const Byte* in, size_t* il, ELzmaStatus* st) {
                return LzmaDec_DecodeToBuf(&dec, o, ol, in, il, LZMA_FINISH_ANY, st);
            });
            LzmaDec_Free(&dec, &kAlloc);
            return r;
        }
        if (c.MethodID == kLzma2) {
            if (c.PropsSize != 1) return -1;
            CLzma2Dec dec;
            Lzma2Dec_CONSTRUCT(&dec)
            if (Lzma2Dec_Allocate(&dec, props[0], &kAlloc) != SZ_OK) return -1;
            Lzma2Dec_Init(&dec);
            long r = pump([&](Byte* o, size_t* ol, const Byte* in, size_t* il, ELzmaStatus* st) {
                return Lzma2Dec_DecodeToBuf(&dec, o, ol, in, il, LZMA_FINISH_ANY, st);
            });
            Lzma2Dec_Free(&dec, &kAlloc);
            return r;
        }
        return -1;  // BCJ, PPMd, multi-coder: full extract handles them
    }

    FdStream in_{};
    CLookToRead2 look_{};
    CSzArEx db_{};
    bool opened_ = false;
};

}  // namespace

extern "C" {

// ["size\tisDir\tname", ...] or null (+ the error in errOut[0]).
JNIEXPORT jobjectArray JNICALL
Java_com_quillandcell_den64_bridge_SevenZip_nativeList(JNIEnv* env, jclass, jint fd, jintArray errOut) {
    Archive a;
    int err = a.open(fd);
    if (err != 0) {
        jint e = err;
        if (errOut) env->SetIntArrayRegion(errOut, 0, 1, &e);
        return nullptr;
    }
    jclass str = env->FindClass("java/lang/String");
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(a.count()), str, nullptr);
    for (UInt32 i = 0; i < a.count(); i++) {
        std::string line = std::to_string(a.size(i)) + "\t" + (a.isDir(i) ? "1" : "0") + "\t" + a.name(i);
        jstring s = env->NewStringUTF(line.c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

// First n bytes of entry `index` into out (byte[] of length >= n). Returns bytes or ERR_ code.
JNIEXPORT jint JNICALL
Java_com_quillandcell_den64_bridge_SevenZip_nativeHead(JNIEnv* env, jclass, jint fd, jint index, jbyteArray out) {
    Archive a;
    int err = a.open(fd);
    if (err != 0) return err;
    const jsize n = env->GetArrayLength(out);
    std::vector<Byte> tmp(static_cast<size_t>(n));
    long got = a.head(static_cast<UInt32>(index), tmp.data(), tmp.size());
    if (got > 0) env->SetByteArrayRegion(out, 0, static_cast<jsize>(got), reinterpret_cast<const jbyte*>(tmp.data()));
    return static_cast<jint>(got);
}

// Whole entry into a direct ByteBuffer. Returns bytes written or an ERR_ code.
JNIEXPORT jint JNICALL
Java_com_quillandcell_den64_bridge_SevenZip_nativeExtract(JNIEnv* env, jclass, jint fd, jint index, jobject buffer) {
    auto* dst = static_cast<Byte*>(env->GetDirectBufferAddress(buffer));
    const jlong cap = env->GetDirectBufferCapacity(buffer);
    if (!dst || cap <= 0) return ERR_TOO_SMALL;
    Archive a;
    int err = a.open(fd);
    if (err != 0) return err;
    return static_cast<jint>(a.extract(static_cast<UInt32>(index), dst, static_cast<size_t>(cap)));
}

}  // extern "C"
