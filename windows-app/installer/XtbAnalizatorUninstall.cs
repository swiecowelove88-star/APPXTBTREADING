using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using System.Windows.Forms;
using Microsoft.Win32;

namespace XtbAnalizatorUninstall
{
    internal static class Program
    {
        [STAThread]
        private static void Main()
        {
            Application.EnableVisualStyles();
            DialogResult answer = MessageBox.Show(
                "Usunąć XTB Analizator PRO?\r\n\r\nZapisane ustawienia i dane pozostaną na tym komputerze.",
                "Odinstaluj XTB Analizator PRO",
                MessageBoxButtons.YesNo,
                MessageBoxIcon.Question,
                MessageBoxDefaultButton.Button2);
            if (answer != DialogResult.Yes) return;

            string appDirectory = AppDomain.CurrentDomain.BaseDirectory.TrimEnd(Path.DirectorySeparatorChar);
            string desktopShortcut = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), "XTB Analizator PRO.lnk");
            string startShortcut = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.StartMenu), "Programs", "XTB Analizator PRO.lnk");
            foreach (Process process in Process.GetProcessesByName("xtb-analizator"))
            {
                try { process.Kill(); process.WaitForExit(3000); }
                catch { }
                finally { process.Dispose(); }
            }
            foreach (Process process in Process.GetProcessesByName("XTBServer"))
            {
                try { process.Kill(); process.WaitForExit(3000); }
                catch { }
                finally { process.Dispose(); }
            }

            string script = Path.Combine(Path.GetTempPath(), "xtb-remove-" + Guid.NewGuid().ToString("N") + ".cmd");
            string registryKey = @"HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\XtbAnalizatorPro";
            string serverExe = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "pl.xtbanalizator.desktop", "XTBServer.exe");
            StringBuilder commands = new StringBuilder();
            commands.AppendLine("@echo off");
            commands.AppendLine("timeout /t 2 /nobreak >nul");
            commands.AppendLine("del /f /q " + Quote(desktopShortcut) + " 2>nul");
            commands.AppendLine("del /f /q " + Quote(startShortcut) + " 2>nul");
            commands.AppendLine("reg delete " + Quote(registryKey) + " /f >nul 2>nul");
            commands.AppendLine("del /f /q " + Quote(serverExe) + " 2>nul");
            commands.AppendLine("rmdir /s /q " + Quote(appDirectory));
            commands.AppendLine("del /f /q " + Quote(script));
            File.WriteAllText(script, commands.ToString(), Encoding.ASCII);
            Process.Start(new ProcessStartInfo("cmd.exe", "/c " + Quote(script))
            {
                CreateNoWindow = true,
                UseShellExecute = false,
                WindowStyle = ProcessWindowStyle.Hidden
            });
        }

        private static string Quote(string value)
        {
            return "\"" + value.Replace("\"", "\"\"") + "\"";
        }
    }
}
