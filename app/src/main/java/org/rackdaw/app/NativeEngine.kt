package org.rackdaw.app

object NativeEngine {
    init { System.loadLibrary("rackdaw") }
    external fun start()
    external fun stop()
    external fun note(slot: Int, note: Int, on: Boolean, velocity: Int)
    external fun swing(amount: Float)
    external fun type(slot: Int, type: Int)
    external fun cell(slot: Int, index: Int, value: Int)
    external fun arrange(slot: Int, bar: Int, pattern: Int)
    external fun clear(slot: Int)
    external fun length(slot: Int, pattern: Int, bars: Int)
    external fun select(slot: Int, pattern: Int)
    external fun param(slot: Int, index: Int, value: Float)
    external fun automate(slot: Int, key: Int, value: Float)
    external fun bank(slot: Int, data: FloatArray?, zones: FloatArray?)
    external fun master(index: Int, value: Float)
    external fun process(data: FloatArray, rate: Int, type: Int, a: Float, b: Float): FloatArray
    external fun kit(slot: Int, channel: Int, sound: Int)
    external fun phase(): Float
    external fun region(start: Int, end: Int, loop: Boolean)
    external fun clicks(metronome: Boolean, countIn: Boolean)
    external fun tempo(bpm: Float)
    external fun playing(on: Boolean)
    external fun songMode(on: Boolean)
    external fun position(): Int
    external fun sample(slot: Int, channel: Int, data: FloatArray?, rate: Int)
    external fun bounce(only: Int): ShortArray
    external fun level(slot: Int): Float
}
