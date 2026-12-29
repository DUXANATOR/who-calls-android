#include <jni.h>
#include <algorithm>
#include <string>
#include <vector>
#include "RHVoice.h"

namespace {
constexpr int rate = 24000;
constexpr int maxSamples = rate * 22;
RHVoice_tts_engine engine = nullptr;  // Serialized by SpeechEngine.java.

struct Utterance {
    std::vector<short> pcm;
    bool valid = true;
};

int checkRate(int hz, void* data) {
    auto& out = *static_cast<Utterance*>(data);
    out.valid = hz == rate;
    return out.valid;
}
int collect(const short* pcm, unsigned int size, void* data) {
    auto& out = *static_cast<Utterance*>(data);
    if (!out.valid || size > maxSamples - out.pcm.size()) {
        out.valid = false;
        return 0;
    }
    out.pcm.insert(out.pcm.end(), pcm, pcm + size);
    return 1;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_duxanator_whocalls_SpeechEngine_open(JNIEnv* env, jclass, jstring directory) {
    if (engine) return JNI_TRUE;
    const char* path = env->GetStringUTFChars(directory, nullptr);
    if (!path) return JNI_FALSE;
    RHVoice_init_params init{};
    init.data_path = init.config_path = path;
    init.callbacks.set_sample_rate = checkRate;
    init.callbacks.play_speech = collect;
    engine = RHVoice_new_tts_engine(&init);
    env->ReleaseStringUTFChars(directory, path);
    return engine != nullptr;
}

extern "C" JNIEXPORT jshortArray JNICALL
Java_io_github_duxanator_whocalls_SpeechEngine_render(JNIEnv* env, jclass, jbyteArray text,
                                                     jboolean man, jint speed, jint pitch) {
    if (!engine) return nullptr;
    const int size = env->GetArrayLength(text);
    if (size <= 0 || size > 4096) return nullptr;
    std::string utf8(size, '\0');
    env->GetByteArrayRegion(text, 0, size, reinterpret_cast<jbyte*>(utf8.data()));
    if (env->ExceptionCheck()) return nullptr;
    RHVoice_synth_params params{};
    params.voice_profile = man ? "Aleksandr" : "Elena";
    params.relative_rate = speed / 100.0;
    params.relative_pitch = pitch / 100.0;
    params.relative_volume = 1.0;
    params.punctuation_mode = RHVoice_punctuation_none;
    Utterance result;
    result.pcm.reserve(rate * 3);
    auto msg = RHVoice_new_message(engine, utf8.c_str(), size, RHVoice_message_text, &params, &result);
    if (!msg) return nullptr;
    const bool success = RHVoice_speak(msg);
    RHVoice_delete_message(msg);
    if (!success || !result.valid || result.pcm.empty()) return nullptr;
    jshortArray samples = env->NewShortArray(result.pcm.size());
    if (samples) env->SetShortArrayRegion(samples, 0, result.pcm.size(), result.pcm.data());
    return samples;
}
