using NAudio.Dsp;

namespace GhostMic;

// Only the most recent FFT window is retained. No microphone audio is persisted.
internal sealed class SpectrumBuffer(int sampleRate)
{
    internal const int Size = 4096;
    internal int SampleRate { get; } = sampleRate;
    private readonly float[] raw = new float[Size], processed = new float[Size];
    private readonly object sync = new();
    private int next, count;
    private long sequence;

    internal void Push(float[] input, int channels, float[] output, int frames)
    {
        // Analysis is optional; never wait for a visualization reader on the audio thread.
        if (!Monitor.TryEnter(sync)) return;
        try
        {
            for (int frame = 0; frame < frames; frame++)
            {
                float mono = 0;
                for (int ch = 0; ch < channels; ch++)
                {
                    float value = input[frame * channels + ch];
                    if (float.IsFinite(value)) mono += value / channels;
                }
                raw[next] = mono;
                processed[next] = output[frame];
                next = (next + 1) % Size;
            }
            count = Math.Min(Size, count + frames);
            sequence += frames;
        }
        finally { Monitor.Exit(sync); }
    }

    internal bool CopyLatest(bool input, float[] destination, ref long last)
    {
        lock (sync)
        {
            if (count < Size || last == sequence) return false;
            var source = input ? raw : processed;
            Array.Copy(source, next, destination, 0, Size - next);
            Array.Copy(source, 0, destination, Size - next, next);
            last = sequence;
            return true;
        }
    }

    internal void Clear()
    {
        lock (sync) { Array.Clear(raw); Array.Clear(processed); next = count = 0; sequence = 0; }
    }
}

internal sealed class SpectrumTransform
{
    private readonly Complex[] fft = new Complex[SpectrumBuffer.Size];
    private readonly float[] window = new float[SpectrumBuffer.Size];
    private readonly float[] bins = new float[SpectrumBuffer.Size / 2 + 1];
    private readonly float scale;
    internal SpectrumTransform()
    {
        for (int i = 0; i < window.Length; i++)
            window[i] = (float)(0.5 - 0.5 * Math.Cos(2 * Math.PI * i / (window.Length - 1)));
        scale = window.Length / window.Sum();
    }
    internal float[] Calculate(float[] samples)
    {
        for (int i = 0; i < fft.Length; i++)
        {
            fft[i].X = samples[i] * window[i];
            fft[i].Y = 0;
        }
        FastFourierTransform.FFT(true, 12, fft);
        for (int i = 0; i < bins.Length; i++)
        {
            float amplitude = MathF.Sqrt(fft[i].X * fft[i].X + fft[i].Y * fft[i].Y) * scale;
            if (i > 0 && i < bins.Length - 1) amplitude *= 2;
            bins[i] = 20 * MathF.Log10(Math.Max(1e-6f, amplitude));
        }
        return bins;
    }
}
