#pragma once
#include <array>
#include <atomic>

struct NoteEvent { int slot, note; bool on; int velocity; };

// Lock-free queue: one producer (UI thread), one consumer (audio thread).
class EventQueue {
public:
    bool push(NoteEvent e) {
        unsigned w = write_.load(std::memory_order_relaxed);
        if (w - read_.load(std::memory_order_acquire) == buf_.size()) return false;
        buf_[w % buf_.size()] = e;
        write_.store(w + 1, std::memory_order_release);
        return true;
    }
    bool pop(NoteEvent& e) {
        unsigned r = read_.load(std::memory_order_relaxed);
        if (r == write_.load(std::memory_order_acquire)) return false;
        e = buf_[r % buf_.size()];
        read_.store(r + 1, std::memory_order_release);
        return true;
    }
private:
    std::array<NoteEvent, 256> buf_{};
    std::atomic<unsigned> write_{0}, read_{0};
};
