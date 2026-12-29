using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace XtbAnalizatorSetup
{
    internal sealed class SetupForm : Form
    {
        [DllImport("user32.dll")] private static extern bool ReleaseCapture();
        [DllImport("user32.dll")] private static extern IntPtr SendMessage(IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

        private readonly Timer frameTimer;
        private readonly Image logo;
        private readonly Label status;
        private readonly Label hint;
        private readonly Button installButton;
        private float phase;
        private float progress;
        private bool installing;
        private bool installed;

        public SetupForm()
        {
            Text = "Instalator XTB Analizator PRO";
            FormBorderStyle = FormBorderStyle.None;
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(630, 448);
            MinimumSize = MaximumSize = Size;
            BackColor = Color.FromArgb(10, 10, 13);
            DoubleBuffered = true;
            ShowInTaskbar = true;
            Icon = Icon.ExtractAssociatedIcon(Assembly.GetExecutingAssembly().Location);
            using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("XTB.Logo.png"))
                logo = stream == null ? null : Image.FromStream(stream);

            Panel titleBar = new Panel { Dock = DockStyle.Top, Height = 38, BackColor = Color.FromArgb(12, 12, 16) };
            titleBar.MouseDown += DragWindow;
            Label title = new Label { Text = "XTB ANALIZATOR PRO  /  INSTALATOR", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(184, 176, 184), Font = new Font("Segoe UI", 9, FontStyle.Bold), Location = new Point(18, 11) };
            titleBar.Controls.Add(title);
            Button closeButton = new Button { Text = "×", FlatStyle = FlatStyle.Flat, ForeColor = Color.FromArgb(190, 182, 190), BackColor = Color.FromArgb(12, 12, 16), Font = new Font("Segoe UI", 15), Size = new Size(40, 38), Location = new Point(ClientSize.Width - 40, 0), Anchor = AnchorStyles.Top | AnchorStyles.Right, TabStop = false };
            closeButton.FlatAppearance.BorderSize = 0;
            closeButton.FlatAppearance.MouseOverBackColor = Color.FromArgb(58, 24, 31);
            closeButton.Click += (s, e) => Close();
            titleBar.Controls.Add(closeButton);
            Controls.Add(titleBar);

            Label kicker = new Label { Text = "RYNEK  ·  WYKRESY  ·  ANALIZA", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(238, 76, 96), Font = new Font("Segoe UI", 8, FontStyle.Bold), Location = new Point(234, 80) };
            Controls.Add(kicker);
            Label heading = new Label { Text = "XTB Analizator PRO", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(248, 246, 248), Font = new Font("Segoe UI", 22, FontStyle.Bold), Location = new Point(230, 109) };
            Controls.Add(heading);
            Label description = new Label { Text = "Twoje narzędzia rynkowe w osobnym oknie Windows.\r\nInstalacja dla bieżącego konta — bez uprawnień administratora.", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(177, 170, 179), Font = new Font("Segoe UI", 9), Location = new Point(233, 154) };
            Controls.Add(description);
            Label items = new Label { Text = "●  Wykresy świecowe i wskaźniki techniczne\r\n●  Rynek, wiadomości i analiza AI\r\n●  Backtester, portfel, opcje CSV i alerty", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(223, 218, 224), Font = new Font("Segoe UI", 9), Location = new Point(234, 222) };
            Controls.Add(items);

            status = new Label { Text = "Gotowy do instalacji", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(243, 239, 244), Font = new Font("Segoe UI", 9, FontStyle.Bold), Location = new Point(42, 342) };
            Controls.Add(status);
            hint = new Label { Text = "Skróty dodam do Menu Start i na pulpit.", AutoSize = true, BackColor = Color.Transparent, ForeColor = Color.FromArgb(142, 135, 145), Font = new Font("Segoe UI", 8), Location = new Point(42, 365) };
            Controls.Add(hint);
            installButton = new Button { Text = "Zainstaluj aplikację", Size = new Size(208, 44), Location = new Point(380, 361), FlatStyle = FlatStyle.Flat, BackColor = Color.FromArgb(220, 29, 54), ForeColor = Color.White, Font = new Font("Segoe UI", 10, FontStyle.Bold), Cursor = Cursors.Hand };
            installButton.FlatAppearance.BorderSize = 0;
            installButton.FlatAppearance.MouseOverBackColor = Color.FromArgb(239, 48, 73);
            installButton.Click += async (s, e) => await InstallOrLaunch();
            Controls.Add(installButton);

            frameTimer = new Timer { Interval = 30 };
            frameTimer.Tick += (s, e) => { phase += .016f; if (installing) progress = (progress + .014f) % 1f; Invalidate(); };
            frameTimer.Start();
        }

        private void DragWindow(object sender, MouseEventArgs e)
        {
            if (e.Button != MouseButtons.Left) return;
            ReleaseCapture();
            SendMessage(Handle, 0xA1, (IntPtr)2, IntPtr.Zero);
        }

        protected override void OnPaintBackground(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.CompositingQuality = CompositingQuality.HighQuality;
            using (LinearGradientBrush baseBrush = new LinearGradientBrush(ClientRectangle, Color.FromArgb(10, 10, 14), Color.FromArgb(27, 12, 17), 24f + (float)Math.Sin(phase * .2f) * 14f))
                g.FillRectangle(baseBrush, ClientRectangle);

            DrawGlow(g, 140 + (float)Math.Sin(phase * .42f) * 30, 188 + (float)Math.Cos(phase * .31f) * 22, 275, Color.FromArgb(171, 27, 48));
            DrawGlow(g, 520 + (float)Math.Cos(phase * .28f) * 26, 110 + (float)Math.Sin(phase * .38f) * 20, 230, Color.FromArgb(74, 34, 43));
            float drift = (phase * 7f) % 26f;
            using (SolidBrush dot = new SolidBrush(Color.FromArgb(21, 181, 139, 151)))
                for (int y = 52; y < ClientSize.Height - 18; y += 26)
                    for (int x = 14; x < ClientSize.Width - 10; x += 26)
                        g.FillEllipse(dot, x + drift, y, 2f, 2f);

            DrawChart(g);
            if (logo != null)
            {
                float lift = (float)Math.Sin(phase * 1.4f) * 5;
                Rectangle logoBounds = new Rectangle(54, 118 + (int)lift, 122, 122);
                float cx = 115f;
                float cy = 179f + lift;
                using (Pen orbit = new Pen(Color.FromArgb(48, 239, 55, 80), 1.2f)) g.DrawEllipse(orbit, cx - 82, cy - 82, 164, 164);
                float angle = phase * .75f;
                float sx = cx + (float)Math.Cos(angle) * 82;
                float sy = cy + (float)Math.Sin(angle) * 82;
                using (SolidBrush sparkGlow = new SolidBrush(Color.FromArgb(58, 255, 54, 78))) g.FillEllipse(sparkGlow, sx - 8, sy - 8, 16, 16);
                using (SolidBrush spark = new SolidBrush(Color.FromArgb(220, 255, 92, 110))) g.FillEllipse(spark, sx - 2, sy - 2, 4, 4);
                g.DrawImage(logo, logoBounds);
            }
            using (Pen border = new Pen(Color.FromArgb(75, 141, 44, 58))) g.DrawRectangle(border, 0, 0, Width - 1, Height - 1);
            using (Pen rule = new Pen(Color.FromArgb(52, 94, 48, 55))) g.DrawLine(rule, 42, 326, 588, 326);
            using (SolidBrush track = new SolidBrush(Color.FromArgb(42, 40, 45))) g.FillRoundedRectangle(track, new Rectangle(42, 418, 286, 5), 3);
            using (LinearGradientBrush flow = new LinearGradientBrush(new Rectangle(42, 418, 286, 5), Color.FromArgb(220, 29, 54), Color.FromArgb(244, 115, 59), 0f))
            {
                Rectangle bar = installing ? new Rectangle(42 + (int)(progress * 270), 418, 58, 5) : new Rectangle(42, 418, 92, 5);
                g.FillRectangle(flow, bar);
            }
        }

        private void DrawChart(Graphics g)
        {
            int left = 54, top = 84, width = 145, height = 220;
            using (Pen grid = new Pen(Color.FromArgb(25, 197, 149, 160)))
                for (int y = top + 20; y < top + height; y += 43) g.DrawLine(grid, left, y, left + width, y);
            int[] values = { 168, 155, 176, 143, 151, 124, 135, 103, 116, 87, 100, 73 };
            for (int i = 0; i < values.Length; i++)
            {
                int x = left + 10 + i * 11;
                int y = top + values[i] - 50;
                bool up = i == 0 || values[i] < values[i - 1];
                Color color = up ? Color.FromArgb(49, 201, 121) : Color.FromArgb(238, 47, 70);
                using (Pen wick = new Pen(color, 2)) g.DrawLine(wick, x, y - 10, x, y + 15);
                using (SolidBrush body = new SolidBrush(color)) g.FillRectangle(body, x - 3, y - 3, 7, 13);
            }
            using (Pen trend = new Pen(Color.FromArgb(205, 239, 61, 83), 2))
                g.DrawLines(trend, new[] { new Point(60, 260), new Point(82, 235), new Point(104, 248), new Point(126, 201), new Point(151, 211), new Point(178, 160), new Point(197, 170) });
        }

        private static void DrawGlow(Graphics g, float cx, float cy, float diameter, Color color)
        {
            using (GraphicsPath path = new GraphicsPath())
            {
                path.AddEllipse(cx - diameter / 2, cy - diameter / 2, diameter, diameter);
                using (PathGradientBrush brush = new PathGradientBrush(path))
                {
                    brush.CenterColor = Color.FromArgb(48, color);
                    brush.SurroundColors = new[] { Color.FromArgb(0, color) };
                    g.FillEllipse(brush, cx - diameter / 2, cy - diameter / 2, diameter, diameter);
                }
            }
        }

        private async Task InstallOrLaunch()
        {
            string appDirectory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "XTB Analizator PRO");
            string app = Path.Combine(appDirectory, "xtb-analizator.exe");
            string uninstaller = Path.Combine(appDirectory, "xtb-analizator-uninstall.exe");
            if (installed)
            {
                if (File.Exists(app)) Process.Start(app);
                Close();
                return;
            }
            if (installing) return;

            installing = true;
            installButton.Enabled = false;
            installButton.Text = "Instaluję…";
            status.Text = "Kopiuję aplikację i tworzę skróty…";
            hint.Text = "Poczekaj chwilę na zakończenie instalacji.";
            try
            {
                Process[] running = Process.GetProcessesByName("xtb-analizator");
                if (running.Length > 0)
                {
                    foreach (Process process in running) process.Dispose();
                    status.Text = "Aplikacja jest teraz otwarta";
                    hint.Text = "Zamknij XTB Analizator PRO i ponów instalację.";
                    installButton.Enabled = true;
                    installButton.Text = "Spróbuj ponownie";
                    return;
                }
                Directory.CreateDirectory(appDirectory);
                using (Stream source = Assembly.GetExecutingAssembly().GetManifestResourceStream("XTB.EmbeddedApp.exe"))
                {
                    if (source == null) throw new InvalidOperationException("Instalator nie zawiera pliku aplikacji. Pobierz go ponownie.");
                    using (FileStream destination = File.Create(app)) await source.CopyToAsync(destination);
                }
                using (Stream source = Assembly.GetExecutingAssembly().GetManifestResourceStream("XTB.Uninstaller.exe"))
                {
                    if (source == null) throw new InvalidOperationException("Instalator nie zawiera programu odinstalowującego.");
                    using (FileStream destination = File.Create(uninstaller)) await source.CopyToAsync(destination);
                }
                string desktop = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
                string programs = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.StartMenu), "Programs");
                Directory.CreateDirectory(programs);
                CreateShortcut(Path.Combine(desktop, "XTB Analizator PRO.lnk"), app);
                CreateShortcut(Path.Combine(programs, "XTB Analizator PRO.lnk"), app);
                using (Microsoft.Win32.RegistryKey key = Microsoft.Win32.Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Uninstall\XtbAnalizatorPro"))
                {
                    key.SetValue("DisplayName", "XTB Analizator PRO");
                    key.SetValue("DisplayVersion", "3.2.0");
                    key.SetValue("Publisher", "XTB Analizator PRO");
                    key.SetValue("InstallLocation", appDirectory);
                    key.SetValue("DisplayIcon", app + ",0");
                    key.SetValue("UninstallString", "\"" + uninstaller + "\"");
                    key.SetValue("NoModify", 1, Microsoft.Win32.RegistryValueKind.DWord);
                    key.SetValue("NoRepair", 1, Microsoft.Win32.RegistryValueKind.DWord);
                }
                installed = true;
                status.Text = "XTB Analizator PRO jest gotowy";
                hint.Text = "Kliknij, aby otworzyć aplikację.";
                installButton.Enabled = true;
                installButton.Text = "Uruchom aplikację";
            }
            catch (Exception ex)
            {
                status.Text = "Instalacja nie została zakończona";
                hint.Text = ex.Message;
                installButton.Enabled = true;
                installButton.Text = "Spróbuj ponownie";
            }
            finally { installing = false; }
        }

        private static void CreateShortcut(string shortcutPath, string targetPath)
        {
            try
            {
                Type shellType = Type.GetTypeFromProgID("WScript.Shell");
                if (shellType == null) return;
                object shell = Activator.CreateInstance(shellType);
                object shortcut = shellType.InvokeMember("CreateShortcut", BindingFlags.InvokeMethod, null, shell, new object[] { shortcutPath });
                Type shortcutType = shortcut.GetType();
                shortcutType.InvokeMember("TargetPath", BindingFlags.SetProperty, null, shortcut, new object[] { targetPath });
                shortcutType.InvokeMember("WorkingDirectory", BindingFlags.SetProperty, null, shortcut, new object[] { Path.GetDirectoryName(targetPath) });
                shortcutType.InvokeMember("Description", BindingFlags.SetProperty, null, shortcut, new object[] { "XTB Analizator PRO — narzędzia analizy rynku" });
                shortcutType.InvokeMember("IconLocation", BindingFlags.SetProperty, null, shortcut, new object[] { targetPath + ",0" });
                shortcutType.InvokeMember("Save", BindingFlags.InvokeMethod, null, shortcut, null);
                if (Marshal.IsComObject(shortcut)) Marshal.ReleaseComObject(shortcut);
                if (Marshal.IsComObject(shell)) Marshal.ReleaseComObject(shell);
            }
            catch { }
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing)
            {
                frameTimer.Stop();
                frameTimer.Dispose();
                if (logo != null) logo.Dispose();
            }
            base.Dispose(disposing);
        }
    }

    internal static class GraphicsExtensions
    {
        public static void FillRoundedRectangle(this Graphics graphics, Brush brush, Rectangle bounds, int radius)
        {
            using (GraphicsPath path = new GraphicsPath())
            {
                int diameter = radius * 2;
                path.AddArc(bounds.X, bounds.Y, diameter, diameter, 180, 90);
                path.AddArc(bounds.Right - diameter, bounds.Y, diameter, diameter, 270, 90);
                path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
                path.AddArc(bounds.X, bounds.Bottom - diameter, diameter, diameter, 90, 90);
                path.CloseFigure();
                graphics.FillPath(brush, path);
            }
        }
    }

    internal static class Program
    {
        [STAThread]
        private static void Main()
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new SetupForm());
        }
    }
}
