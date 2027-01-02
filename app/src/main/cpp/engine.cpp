#include <jni.h>
#include <oboe/Oboe.h>
#include <memory>
#include <mutex>
#include "event_queue.h"
#include "rack.h"

class Engine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    Rack rack;
    void start() { std::lock_guard<std::mutex> g(lock_); running_ = true; open(); }
    void stop() { std::lock_guard<std::mutex> g(lock_); running_ = false; close(); rack.playing.store(false); }
    void note(int slot, int n, bool on, int v) { queue_.push({slot, n, on, v}); }
    // The audio stream is closed while the sample is swapped.
    void sample(int slot, int ch, SamplePtr s) {
        std::lock_guard<std::mutex> g(lock_);
        close();
        rack.slots[slot].drums.sample[ch] = std::move(s);
        if (running_) open();
    }
    void bank(int slot, std::shared_ptr<const Bank> b) {
        std::lock_guard<std::mutex> g(lock_);
        close();
        auto& synth = rack.slots[slot].synth;
        synth.reset();
        synth.bank = std::move(b);
        if (running_) open();
    }
    // only >= 0 mutes every other machine, for stems.
    std::vector<int16_t> render(int only) {
        std::unique_ptr<Rack> copy;
        { std::lock_guard<std::mutex> g(lock_); copy = rack.copy(); }
        if (only >= 0) for (int k = 0; k < Rack::kSlots; ++k) {
            copy->slots[k].params[MUTE].store(k == only ? 0.f : 1.f);
            copy->slots[k].params[SOLO].store(0);
        }
        return bounce(*copy);
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void* data, int32_t frames) override {
        NoteEvent e;
        while (queue_.pop(e)) {
            if (Rack::sampler(rack.slots[e.slot].type.load())) {  // audition a channel
                if (e.on) rack.slots[e.slot].drums.trigger(1 << e.note);
                continue;
            }
            auto& synth = rack.slots[e.slot].synth;
            synth.sampled = rack.slots[e.slot].type.load() == Rack::PCM;
            synth.bass = rack.slots[e.slot].type.load() == Rack::BASS;
            synth.pluck = rack.slots[e.slot].type.load() == Rack::STRINGS;
            synth.table = rack.slots[e.slot].type.load() == Rack::WAVE;
            synth.unison = rack.slots[e.slot].params[UNISON].load();
            e.on ? synth.noteOn(e.note, e.velocity) : synth.noteOff(e.note);
        }
        rack.process(static_cast<float*>(data), frames);
        return oboe::DataCallbackResult::Continue;
    }
    // Reopen after headphones are plugged in or removed.
    void onErrorAfterClose(oboe::AudioStream*, oboe::Result) override {
        std::lock_guard<std::mutex> g(lock_);
        stream_.reset();
        if (running_) open();
    }
private:
    void open() {
        if (stream_) return;
        oboe::AudioStreamBuilder b;
        b.setPerformanceMode(oboe::PerformanceMode::LowLatency)
         ->setSharingMode(oboe::SharingMode::Exclusive)
         ->setFormat(oboe::AudioFormat::Float)
         ->setFormatConversionAllowed(true)
         ->setChannelCount(oboe::ChannelCount::Stereo)
         ->setChannelConversionAllowed(true)
         ->setDataCallback(this)
         ->setErrorCallback(this);
        if (b.openStream(stream_) != oboe::Result::OK) return;
        rack.prepare(static_cast<float>(stream_->getSampleRate()));
        stream_->requestStart();
    }
    void close() {
        if (!stream_) return;
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
    std::mutex lock_;
    bool running_ = false;
    std::shared_ptr<oboe::AudioStream> stream_;
    EventQueue queue_;
};

static Engine engine;
#define JNI(type, name) extern "C" JNIEXPORT type JNICALL Java_org_rackdaw_app_NativeEngine_##name
static Rack::Slot& slot(int k) { return engine.rack.slots[k]; }
JNI(void, start)(JNIEnv*, jobject) { engine.start(); }
JNI(void, stop)(JNIEnv*, jobject) { engine.stop(); }
JNI(void, note)(JNIEnv*, jobject, jint k, jint n, jboolean on, jint v) { engine.note(k, n, on, v); }
JNI(void, type)(JNIEnv*, jobject, jint k, jint t) { slot(k).type.store(t); }
JNI(void, cell)(JNIEnv*, jobject, jint k, jint i, jint v) { slot(k).cells[i].store(v); }
JNI(void, arrange)(JNIEnv*, jobject, jint k, jint bar, jint p) { slot(k).song[bar].store(p); }
JNI(void, clear)(JNIEnv*, jobject, jint k) { for (auto& c : slot(k).cells) c.store(0); for (auto& v : slot(k).lanes) v.store(NAN); }
JNI(void, length)(JNIEnv*, jobject, jint k, jint p, jint bars) { slot(k).lengths[p].store(bars); }
JNI(void, select)(JNIEnv*, jobject, jint k, jint p) { slot(k).selected.store(p); }
JNI(void, param)(JNIEnv*, jobject, jint k, jint i, jfloat v) { slot(k).params[i].store(v); slot(k).held[i].store(NAN); }
JNI(void, automate)(JNIEnv*, jobject, jint k, jint i, jfloat v) { if (i >= 0 && i < LANES * Rack::kPoints) slot(k).lanes[i].store(v); }
JNI(void, master)(JNIEnv*, jobject, jint i, jfloat v) { engine.rack.master[i].store(v); }
JNI(void, swing)(JNIEnv*, jobject, jfloat v) { engine.rack.swing.store(v); }
JNI(jfloat, phase)(JNIEnv*, jobject) { return engine.rack.phase.load(); }
JNI(void, region)(JNIEnv*, jobject, jint start, jint end, jboolean loop) {
    engine.rack.startBar.store(start); engine.rack.loopEnd.store(end); engine.rack.loop.store(loop);
}
JNI(void, clicks)(JNIEnv*, jobject, jboolean metronome, jboolean countIn) {
    engine.rack.metronome.store(metronome); engine.rack.countIn.store(countIn);
}
JNI(void, tempo)(JNIEnv*, jobject, jfloat bpm) { engine.rack.tempo.store(bpm); }
JNI(void, playing)(JNIEnv*, jobject, jboolean on) { engine.rack.playing.store(on); }
JNI(void, songMode)(JNIEnv*, jobject, jboolean on) { engine.rack.songMode.store(on); }
JNI(jint, position)(JNIEnv*, jobject) { return engine.rack.position.load(); }
// Puts generated sound number id on a drum channel.
JNI(void, kit)(JNIEnv*, jobject, jint k, jint ch, jint id) {
    auto s = std::make_shared<Sample>(*builtIn(id));
    s->custom = true;
    engine.sample(k, ch, s);
}
// A null array restores the built-in sound.
JNI(void, sample)(JNIEnv* env, jobject, jint k, jint ch, jfloatArray data, jint rate) {
    if (!data) { if (slot(k).drums.sample[ch]->custom) engine.sample(k, ch, builtIn(ch)); return; }
    auto s = std::make_shared<Sample>();
    s->custom = true;
    s->rate = static_cast<float>(rate);
    s->data.resize(env->GetArrayLength(data));
    env->GetFloatArrayRegion(data, 0, static_cast<jsize>(s->data.size()), s->data.data());
    engine.sample(k, ch, s);
}
// Peak of one machine, or of the whole mix for -1.
JNI(jfloat, level)(JNIEnv*, jobject, jint k) { return k < 0 ? engine.rack.level.load() : slot(k).level.load(); }
JNI(jshortArray, bounce)(JNIEnv* env, jobject, jint only) {
    const auto pcm = engine.render(only);
    jshortArray out = env->NewShortArray(static_cast<jsize>(pcm.size()));
    if (out && !pcm.empty()) env->SetShortArrayRegion(out, 0, static_cast<jsize>(pcm.size()), pcm.data());
    return out;
}
// 13 numbers per zone, matching Sf2.kt. A null array removes the sound.
JNI(void, bank)(JNIEnv* env, jobject, jint k, jfloatArray data, jfloatArray zones) {
    if (!data || !zones) { if (slot(k).synth.bank) engine.bank(k, nullptr); return; }
    auto b = std::make_shared<Bank>();
    b->data.resize(env->GetArrayLength(data));
    env->GetFloatArrayRegion(data, 0, static_cast<jsize>(b->data.size()), b->data.data());
    std::vector<float> z(env->GetArrayLength(zones));
    env->GetFloatArrayRegion(zones, 0, static_cast<jsize>(z.size()), z.data());
    for (size_t i = 0; i + 13 <= z.size(); i += 13) {
        const float* v = &z[i];
        b->zones.push_back({int(v[0]), int(v[1]), int(v[2]), int(v[3]), int(v[4]), v[5], v[6],
                            int(v[7]), int(v[8]), int(v[9]), int(v[10]), v[11], v[12] > .5f});
    }
    engine.bank(k, b);
}
// Runs one effect over a whole sample, for the WAV editor. Echoes get a one second tail.
JNI(jfloatArray, process)(JNIEnv* env, jobject, jfloatArray in, jint rate, jint type, jfloat a, jfloat b) {
    const int length = env->GetArrayLength(in);
    const int total = length + (type == Effect::DELAY || type == Effect::REVERB ? rate : 0);
    std::vector<float> data(total);
    env->GetFloatArrayRegion(in, 0, length, data.data());
    Effect effect;
    for (int at = 0; at < total; at += 256)
        effect.process(data.data() + at, std::min(256, total - at), static_cast<float>(rate), type, a, b);
    jfloatArray out = env->NewFloatArray(total);
    if (out) env->SetFloatArrayRegion(out, 0, total, data.data());
    return out;
}
