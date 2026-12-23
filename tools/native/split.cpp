// AI 반주 모델을 MNN 엔진으로 돌리는 얇은 다리. 만드는 법은 build.sh
#include <jni.h>
#include <memory>
#include <new>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

namespace {
struct Net {
    std::unique_ptr<MNN::Interpreter, void (*)(MNN::Interpreter*)> net{nullptr, MNN::Interpreter::destroy};
    MNN::Session* session = nullptr;
    MNN::Tensor* in = nullptr;
    MNN::Tensor* out = nullptr;
    int size = 0;
};
}

extern "C" __attribute__((visibility("default"))) void* split_open(const char* path, int bins, int times, int threads) {
    auto n = std::make_unique<Net>();
    n->net.reset(MNN::Interpreter::createFromFile(path));
    if (!n->net) return nullptr;
    MNN::ScheduleConfig c;
    c.type = MNN_FORWARD_CPU;
    c.numThread = threads;
    MNN::BackendConfig b;
    b.precision = MNN::BackendConfig::Precision_Low; // 16비트. 칩이 못 하면 엔진이 알아서 32비트로 해요
    b.power = MNN::BackendConfig::Power_Normal;
    c.backendConfig = &b;
    n->session = n->net->createSession(c);
    if (!n->session) return nullptr;
    n->in = n->net->getSessionInput(n->session, nullptr);
    n->net->resizeTensor(n->in, {1, 4, bins, times});
    n->net->resizeSession(n->session);
    n->net->releaseModel(); // 파일 내용은 이제 필요 없어요
    n->out = n->net->getSessionOutput(n->session, nullptr);
    n->size = 4 * bins * times;
    if (n->in->elementSize() < n->size || n->out->elementSize() < n->size) return nullptr;
    return n.release();
}

extern "C" __attribute__((visibility("default"))) int split_run(void* h, const float* x, float* y) {
    auto* n = static_cast<Net*>(h);
    std::unique_ptr<MNN::Tensor> in(MNN::Tensor::create<float>(n->in->shape(), const_cast<float*>(x), MNN::Tensor::CAFFE));
    if (!n->in->copyFromHostTensor(in.get())) return 1;
    if (n->net->runSession(n->session) != MNN::NO_ERROR) return 2;
    std::unique_ptr<MNN::Tensor> out(MNN::Tensor::create<float>(n->out->shape(), y, MNN::Tensor::CAFFE));
    return n->out->copyToHostTensor(out.get()) ? 0 : 3;
}

extern "C" __attribute__((visibility("default"))) void split_close(void* h) { delete static_cast<Net*>(h); }

extern "C" JNIEXPORT jlong JNICALL Java_com_example_ytplaylist_SplitNet_open(JNIEnv* e, jclass, jstring path, jint bins, jint times, jint threads) {
    const char* p = e->GetStringUTFChars(path, nullptr);
    void* h = nullptr;
    try { h = split_open(p, bins, times, threads); } catch (const std::bad_alloc&) { h = nullptr; }
    e->ReleaseStringUTFChars(path, p);
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jint JNICALL Java_com_example_ytplaylist_SplitNet_run(JNIEnv* e, jclass, jlong h, jobject in, jobject out) {
    auto* x = static_cast<float*>(e->GetDirectBufferAddress(in));
    auto* y = static_cast<float*>(e->GetDirectBufferAddress(out));
    auto* n = reinterpret_cast<Net*>(h);
    if (!x || !y || !n || e->GetDirectBufferCapacity(in) < n->size || e->GetDirectBufferCapacity(out) < n->size) return 4;
    try { return split_run(n, x, y); } catch (const std::bad_alloc&) { return 5; }
}

extern "C" JNIEXPORT void JNICALL Java_com_example_ytplaylist_SplitNet_close(JNIEnv*, jclass, jlong h) { split_close(reinterpret_cast<void*>(h)); }
