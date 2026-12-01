using System.Drawing.Drawing2D;

namespace GhostMic;

public sealed partial class MainWindow
{
    private Form? spectrumWindow;
    private void ShowSpectrogram()
    {
        if (spectrumWindow is { IsDisposed: false }) { spectrumWindow.Activate(); return; }
        var dialog = new Form
        {
            Text = "Ghost Mic — Live spectrogram", ClientSize = new Size(780, 370),
            MinimumSize = new Size(600, 300), BackColor = Theme.Background, ForeColor = Theme.Text,
            Font = Font, StartPosition = FormStartPosition.CenterParent, ShowInTaskbar = false
        };
        spectrumWindow = dialog;
        var toolbar = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 42, Padding = new Padding(8), WrapContents = false };
        var source = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, Width = 138 };
        source.Items.AddRange(["Processed output", "Raw input"]); source.SelectedIndex = 0;
        var range = new ComboBox { DropDownStyle = ComboBoxStyle.DropDownList, Width = 100 };
        range.Items.AddRange(["0–4 kHz", "0–8 kHz", "Full band"]); range.SelectedIndex = 0;
        var cutoff = new NumericUpDown { Minimum = hpNumber.Minimum, Maximum = hpNumber.Maximum, Value = hpNumber.Value,
            Width = 75, AccessibleName = "High-pass cutoff in Hz" };
        var enabled = new CheckBox { Text = "High-pass", Checked = highPass.Checked, AutoSize = true };
        var unit = new Label { Text = "Hz", AutoSize = true, Margin = new Padding(1, 6, 8, 0) };
        var plot = new Waterfall { Dock = DockStyle.Fill, AccessibleName = "Live microphone frequency over time" };
        toolbar.Controls.AddRange([source, range, enabled, cutoff, unit]);
        dialog.Controls.Add(plot); dialog.Controls.Add(toolbar);
        cutoff.Enabled = enabled.Checked;
        cutoff.ValueChanged += (_, _) => hpNumber.Value = cutoff.Value;
        enabled.CheckedChanged += (_, _) => highPass.Checked = enabled.Checked;
        void Sync(object? sender, EventArgs e) { cutoff.Value = hpNumber.Value; enabled.Checked = highPass.Checked; cutoff.Enabled = enabled.Checked; }
        hpNumber.ValueChanged += Sync; highPass.CheckedChanged += Sync;
        source.SelectedIndexChanged += (_, _) => plot.Reset();
        range.SelectedIndexChanged += (_, _) => plot.Reset();
        var tick = new System.Windows.Forms.Timer { Interval = 50 };
        tick.Tick += (_, _) =>
        {
            if (!dialog.Visible || dialog.WindowState == FormWindowState.Minimized || !Visible || WindowState == FormWindowState.Minimized)
            {
                engine.SpectrumEnabled = false; return;
            }
            if (!engine.SpectrumEnabled) { engine.Spectrum?.Clear(); plot.Reset(); engine.SpectrumEnabled = true; }
            var data = engine.Running ? engine.Spectrum : null;
            plot.UpdateFrame(data, source.SelectedIndex == 1, range.SelectedIndex, highPass.Checked ? (int)hpNumber.Value : 0);
        };
        dialog.FormClosed += (_, _) =>
        {
            tick.Stop(); tick.Dispose();
            engine.SpectrumEnabled = false; engine.Spectrum?.Clear();
            hpNumber.ValueChanged -= Sync; highPass.CheckedChanged -= Sync; spectrumWindow = null;
        };
        dialog.Show(this);
        engine.Spectrum?.Clear(); engine.SpectrumEnabled = true; tick.Start();
    }
}

internal sealed class Waterfall : Control
{
    private const int Columns = 200, Rows = 192;
    private readonly Bitmap history = new(Columns, Rows);
    private readonly float[] samples = new float[SpectrumBuffer.Size];
    private readonly SpectrumTransform transform = new();
    private readonly Color[] palette = Enumerable.Range(0, 256).Select(i =>
    {
        float t = i / 255f;
        return Color.FromArgb((int)(255 * Math.Clamp(3*t-1, 0, 1)),
            (int)(255 * Math.Clamp(3*t-0.8f, 0, 1)), (int)(255 * Math.Clamp(3*t, 0, 1)));
    }).ToArray();
    private SpectrumBuffer? session;
    private long sequence;
    private int column, maxHz = 4000, cutoffHz;
    private bool hasData;
    internal Waterfall() { DoubleBuffered = true; Reset(); }
    internal void Reset()
    {
        using var g = Graphics.FromImage(history);
        g.Clear(Color.Black); column = 0; sequence = 0; hasData = false; Invalidate();
    }
    internal void UpdateFrame(SpectrumBuffer? data, bool raw, int range, int cutoff)
    {
        if (!ReferenceEquals(data, session)) { session = data; Reset(); }
        cutoffHz = cutoff;
        if (data == null) { Invalidate(); return; }
        maxHz = Math.Min(data.SampleRate / 2, range switch { 0 => 4000, 1 => 8000, _ => data.SampleRate / 2 });
        if (data.CopyLatest(raw, samples, ref sequence))
        {
            var bins = transform.Calculate(samples);
            for (int y = 0; y < Rows; y++)
            {
                int low = Math.Clamp((int)Math.Floor((Rows - 1 - y) * (double)maxHz / Rows * SpectrumBuffer.Size / data.SampleRate), 0, bins.Length - 1);
                int high = Math.Clamp((int)Math.Ceiling((Rows - y) * (double)maxHz / Rows * SpectrumBuffer.Size / data.SampleRate), low, bins.Length - 1);
                float db = -120;
                for (int i = low; i <= high; i++) db = Math.Max(db, bins[i]);
                int color = (int)(255 * Math.Clamp((db + 90) / 90, 0, 1));
                history.SetPixel(column, y, palette[color]);
            }
            column = (column + 1) % Columns; hasData = true;
        }
        Invalidate();
    }
    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics; g.Clear(Theme.Background);
        var area = new Rectangle(62, 12, Math.Max(1, Width-78), Math.Max(1, Height-60));
        g.InterpolationMode = InterpolationMode.NearestNeighbor;
        int first = (int)((Columns-column) * (double)area.Width / Columns);
        if (first > 0) g.DrawImage(history, new Rectangle(area.X, area.Y, first, area.Height), column, 0, Columns-column, Rows, GraphicsUnit.Pixel);
        if (column > 0) g.DrawImage(history, new Rectangle(area.X+first, area.Y, area.Width-first, area.Height), 0, 0, column, Rows, GraphicsUnit.Pixel);
        using var text = new SolidBrush(Theme.Text);
        using var marker = new Pen(Color.White, 1) { DashStyle = DashStyle.Dash };
        for (int i = 0; i <= 4; i++)
        {
            int hz = maxHz * i / 4;
            float y = area.Bottom - area.Height * i / 4f;
            g.DrawString(hz >= 1000 ? $"{hz/1000.0:0.#}k" : $"{hz} Hz", Font, text, 2, y-8);
        }
        if (cutoffHz > 0 && cutoffHz <= maxHz)
        {
            float y = area.Bottom - area.Height * cutoffHz / (float)maxHz;
            g.DrawLine(marker, area.Left, y, area.Right, y);
            g.DrawString($"{cutoffHz} Hz cutoff", Font, text, area.Left+4, Math.Max(area.Top, y-18));
        }
        g.DrawString("Older  ·  ~10 s history", Font, text, area.Left, area.Bottom+4);
        g.DrawString("Now", Font, text, area.Right-36, area.Bottom+4);
        g.DrawString("−90 dBFS                                      0 dBFS", Font, text, area.Left, area.Bottom+23);
        int legendWidth = Math.Min(170, area.Width / 3);
        for (int x = 0; x < legendWidth; x++)
        {
            using var p = new Pen(palette[x*255/Math.Max(1,legendWidth-1)]);
            g.DrawLine(p, area.Left+80+x, area.Bottom+25, area.Left+80+x, area.Bottom+37);
        }
        if (!hasData) g.DrawString("Start microphone or microphone test to see live audio.", Font, text, area.Left+12, area.Top+12);
    }
    protected override void Dispose(bool disposing) { if (disposing) history.Dispose(); base.Dispose(disposing); }
}
