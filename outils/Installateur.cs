// Installateur de Values Adopt Me. Compilé avec le C# fourni par Windows (voir construire-exe.sh).
// Avec une archive « app.zip » à l'intérieur, il installe ; sans elle, il désinstalle.
using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

static class Installateur
{
    const string Nom = "Values Adopt Me";
    const string Cle = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\ValuesAdoptMe";
    const string Options = "--enable-preview --enable-native-access=ALL-UNNAMED -Xmx500m -XX:+UseG1GC -XX:InitiatingHeapOccupancyPercent=85 -XX:G1HeapRegionSize=32m -Djournal=1 -cp app\\* fr.shadeleo.petvalues.desktop.MainKt";
    static string dossier = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "ValuesAdoptMe");
    static bool raccourcis = true;

    static string Java { get { return Path.Combine(dossier, "java", "bin", "javaw.exe"); } }
    static string[] Raccourcis
    {
        get
        {
            return new[] {
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), Nom + ".lnk"),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), Nom + ".lnk") };
        }
    }

    [STAThread]
    static int Main(string[] args)
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        // « /test dossier » : copie seulement les fichiers, sans fenêtre ni raccourci.
        bool test = args.Length == 2 && args[0] == "/test";
        if (test) { dossier = Path.GetFullPath(args[1]); raccourcis = false; }
        using (Stream archive = Assembly.GetExecutingAssembly().GetManifestResourceStream("app.zip"))
        {
            if (archive == null) return Desinstaller();
            if (test) { Installer(archive, delegate { }); return 0; }
            return Fenetre(archive);
        }
    }

    static int Fenetre(Stream archive)
    {
        Exception erreur = null;
        Form f = new Form {
            Text = Nom, ClientSize = new Size(420, 170), BackColor = Color.FromArgb(178, 240, 255), StartPosition = FormStartPosition.CenterScreen,
            FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false, ControlBox = false,
            Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath), AutoScaleMode = AutoScaleMode.Dpi };
        Label titre = new Label { Text = Nom, Font = new Font("Segoe UI", 18, FontStyle.Bold), ForeColor = Color.FromArgb(29, 36, 51), AutoSize = true, Location = new Point(20, 20) };
        Label texte = new Label { Text = "Installation en cours…", Font = new Font("Segoe UI", 11), ForeColor = Color.FromArgb(29, 36, 51), AutoSize = true, Location = new Point(23, 68) };
        ProgressBar barre = new ProgressBar { Location = new Point(24, 108), Size = new Size(372, 24), Maximum = 100 };
        f.Controls.AddRange(new Control[] { titre, texte, barre });
        f.Shown += delegate
        {
            new Thread(delegate()
            {
                try { Installer(archive, delegate(int p) { f.BeginInvoke((Action)delegate { barre.Value = p; }); }); }
                catch (Exception e) { erreur = e; }
                f.BeginInvoke((Action)f.Close);
            }) { IsBackground = true }.Start();
        };
        Application.Run(f);
        if (erreur != null)
        {
            MessageBox.Show("L'installation n'a pas marché.\n\n" + erreur.Message, Nom, MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
        Process.Start(new ProcessStartInfo(Java, Options) { WorkingDirectory = dossier, UseShellExecute = false });
        MessageBox.Show("C'est installé, et l'app est lancée !\n\nPour la relancer plus tard : double-clique sur l'icône « " + Nom + " » du Bureau, ou cherche « Values » dans le menu Démarrer.",
            Nom, MessageBoxButtons.OK, MessageBoxIcon.Information);
        return 0;
    }

    static void Installer(Stream archive, Action<int> avance)
    {
        FermerApp();
        Directory.CreateDirectory(Path.Combine(dossier, "donnees"));
        // Les anciens .jar partent : deux versions ensemble se mélangeraient. Les réglages (donnees) ne bougent pas.
        string app = Path.Combine(dossier, "app");
        if (Directory.Exists(app)) foreach (string jar in Directory.GetFiles(app, "*.jar")) File.Delete(jar);
        string racine = Path.GetFullPath(dossier) + Path.DirectorySeparatorChar;
        using (ZipArchive zip = new ZipArchive(archive))
        {
            int fait = 0;
            foreach (ZipArchiveEntry e in zip.Entries)
            {
                avance(++fait * 100 / zip.Entries.Count);
                string but = Path.GetFullPath(Path.Combine(dossier, e.FullName));
                if (!but.StartsWith(racine)) throw new IOException("Archive incorrecte");
                if (e.FullName.EndsWith("/") || e.FullName.EndsWith("\\")) { Directory.CreateDirectory(but); continue; }
                Directory.CreateDirectory(Path.GetDirectoryName(but));
                e.ExtractToFile(but, true);
            }
        }
        if (!raccourcis) return;
        dynamic shell = Activator.CreateInstance(Type.GetTypeFromProgID("WScript.Shell"));
        foreach (string chemin in Raccourcis)
        {
            dynamic lien = shell.CreateShortcut(chemin);
            lien.TargetPath = Java; lien.Arguments = Options; lien.WorkingDirectory = dossier;
            lien.IconLocation = Path.Combine(dossier, "values.ico"); lien.Description = Nom;
            lien.Save();
        }
        using (RegistryKey k = Registry.CurrentUser.CreateSubKey(Cle))
        {
            k.SetValue("DisplayName", Nom);
            k.SetValue("DisplayIcon", Path.Combine(dossier, "values.ico"));
            k.SetValue("Publisher", "Shadeleo");
            k.SetValue("UninstallString", "\"" + Path.Combine(dossier, "Desinstaller.exe") + "\"");
            k.SetValue("NoModify", 1); k.SetValue("NoRepair", 1);
        }
    }

    /// Ferme seulement l'app installée ici : ses fichiers ne peuvent pas être remplacés tant qu'elle tourne.
    static void FermerApp()
    {
        foreach (Process p in Process.GetProcessesByName("javaw"))
        {
            try
            {
                if (!string.Equals(p.MainModule.FileName, Java, StringComparison.OrdinalIgnoreCase)) continue;
                p.Kill(); p.WaitForExit(5000);
            }
            catch (System.ComponentModel.Win32Exception) { }
            catch (InvalidOperationException) { }
        }
    }

    static int Desinstaller()
    {
        if (MessageBox.Show("Enlever " + Nom + " de ce PC ?\n\nTes pets et values modifiés sont gardés dans le dossier « donnees ».", Nom, MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return 0;
        try
        {
            FermerApp();
            foreach (string r in Raccourcis) if (File.Exists(r)) File.Delete(r);
            foreach (string d in new[] { "java", "app" }) { string c = Path.Combine(dossier, d); if (Directory.Exists(c)) Directory.Delete(c, true); }
            Registry.CurrentUser.DeleteSubKey(Cle, false);
        }
        catch (Exception e) { MessageBox.Show("Tout n'a pas pu être enlevé.\n\n" + e.Message, Nom, MessageBoxButtons.OK, MessageBoxIcon.Error); return 1; }
        MessageBox.Show("C'est enlevé.", Nom, MessageBoxButtons.OK, MessageBoxIcon.Information);
        return 0;
    }
}
