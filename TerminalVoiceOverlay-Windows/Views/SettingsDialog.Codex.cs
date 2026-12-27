using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using TerminalVoiceOverlay.Services;

namespace TerminalVoiceOverlay.Views;

/// <summary>Karte "Gutes Deutsch": Anmeldung mit dem ChatGPT-Konto, Modell, Denkstufe und Haekchen.</summary>
public partial class SettingsDialog
{
    private sealed record Choice(string Id, string Label)
    {
        public override string ToString() => Label;
    }

    private static readonly string[] BasicEfforts = { "low", "medium", "high" };

    private readonly CancellationTokenSource _codexClosed = new();
    private List<CodexModelInfo> _codexModels = new();
    private string _codexEffort = GermanRewrite.DefaultEffort;
    private bool _codexFilling;
    /// <summary>Waehrend der Anmeldung darf ein spaet fertiges Laden der Modelle den Status nicht ueberschreiben.</summary>
    private bool _codexLoggingIn;

    private void InitGermanRewrite()
    {
        var saved = GermanRewrite.Load();
        _codexEffort = saved.Effort;
        GermanRewriteCheck.IsChecked = saved.Enabled;
        // Bis die Liste geladen ist (oder ohne Netz) steht die gespeicherte Wahl da.
        FillCodexModels(new List<CodexModelInfo> { new(saved.Model, saved.Model, Array.Empty<string>()) }, saved.Model);

        CodexModelBox.SelectionChanged += (_, _) => { if (!_codexFilling) FillCodexEfforts(); };
        CodexEffortBox.SelectionChanged += (_, _) =>
        {
            if (!_codexFilling && CodexEffortBox.SelectedItem is Choice c) _codexEffort = c.Id;
        };
        BtnCodexLogin.Click += async (_, _) => await LoginCodexAsync();
        BtnCodexLogout.Click += async (_, _) => await LogoutCodexAsync();
        Closed += (_, _) => _codexClosed.Cancel();
        InitProjects(saved);

        UpdateCodexState();
        if (CodexAccount.IsConnected) _ = LoadCodexModelsAsync();
    }

    private void SaveGermanRewrite()
    {
        try
        {
            var settings = new GermanRewrite.Settings(GermanRewriteCheck.IsChecked == true,
                SelectedModel, _codexEffort, SelectedProject, _projectFolders.ToArray());
            GermanRewrite.Save(settings);
            // Neu gewaehltes Projekt gleich einlesen, nicht erst beim ersten Diktat.
            if (settings.Enabled && CodexAccount.IsConnected)
                ProjectKnowledge.RefreshInBackground(settings.Project, settings.Model, now: true);
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Die Einstellung für gutes Deutsch konnte nicht gespeichert werden: {ex.Message}",
                "Hinweis", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private string SelectedModel => (CodexModelBox.SelectedItem as Choice)?.Id ?? GermanRewrite.DefaultModel;

    // ── Projekt ──

    /// <summary>Alle eigenen Ordner, auch gerade nicht erreichbare: sie werden nur ausgeblendet, nie vergessen.</summary>
    private List<string> _projectFolders = new();
    private List<string> _repoProjects = new();

    private string SelectedProject => (ProjectBox.SelectedItem as Choice)?.Id ?? "";

    private void InitProjects(GermanRewrite.Settings saved)
    {
        _projectFolders = (saved.Folders ?? ProjectKnowledge.DefaultFolders).ToList();
        FillProjects(saved.Project);
        ProjectBox.SelectionChanged += (_, _) => UpdateProjectState();
        BtnProjectRead.Click += (_, _) =>
        {
            var (project, model) = (SelectedProject, SelectedModel);
            _ = Task.Run(() => ProjectKnowledge.ReadAsync(project, model));
        };
        BtnProjectFolder.Click += (_, _) => AddProjectFolder();

        void OnChanged() => Dispatcher.BeginInvoke(UpdateProjectState);
        ProjectKnowledge.Changed += OnChanged;
        Closed += (_, _) => ProjectKnowledge.Changed -= OnChanged;
        _ = LoadRepoProjectsAsync();
    }

    private async Task LoadRepoProjectsAsync()
    {
        var projects = await Task.Run(ProjectKnowledge.RepoProjects);
        if (_codexClosed.IsCancellationRequested) return;
        _repoProjects = projects;
        FillProjects(SelectedProject);
    }

    private void FillProjects(string selected)
    {
        // Das gewaehlte Projekt bleibt immer in der Liste, auch bevor die Repo-Projekte geladen sind.
        var paths = _projectFolders.Where(System.IO.Directory.Exists).Concat(_repoProjects).ToList();
        if (selected.Length > 0 && !paths.Contains(selected, StringComparer.OrdinalIgnoreCase)) paths.Insert(0, selected);
        ProjectBox.Items.Clear();
        ProjectBox.Items.Add(new Choice("", "Kein Projekt — nur gutes Deutsch"));
        foreach (var path in paths.Distinct(StringComparer.OrdinalIgnoreCase))
            ProjectBox.Items.Add(new Choice(path, _projectFolders.Contains(path, StringComparer.OrdinalIgnoreCase)
                ? $"{ProjectKnowledge.NameOf(path)}  ({path})" : ProjectKnowledge.NameOf(path)));
        ProjectBox.SelectedItem = ProjectBox.Items.Cast<Choice>()
            .First(c => string.Equals(c.Id, selected, StringComparison.OrdinalIgnoreCase));
    }

    private void UpdateProjectState()
    {
        var project = SelectedProject;
        var connected = CodexAccount.IsConnected;
        ProjectBox.IsEnabled = connected;
        BtnProjectFolder.IsEnabled = connected;
        BtnProjectRead.IsEnabled = connected && project.Length > 0 && !ProjectKnowledge.IsPending(project);
        ProjectStatus.Visibility = project.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        if (project.Length == 0) return;
        var (text, ok) = ProjectKnowledge.Status(project);
        ProjectStatus.Text = text;
        ProjectStatus.Foreground = new SolidColorBrush(ok ? Color.FromRgb(0x16, 0xA3, 0x4A) : Color.FromRgb(0xE5, 0x39, 0x35));
    }

    private void AddProjectFolder()
    {
        var dialog = new Microsoft.Win32.OpenFolderDialog { Title = "Projektordner auswählen" };
        if (dialog.ShowDialog(this) != true) return;
        var folder = dialog.FolderName;
        // Ein ganzes Laufwerk waere kein Projekt und hat keinen Namen.
        if (ProjectKnowledge.NameOf(folder).Length == 0 || System.IO.Path.GetPathRoot(folder) == folder) return;
        if (!_projectFolders.Concat(_repoProjects).Contains(folder, StringComparer.OrdinalIgnoreCase)) _projectFolders.Add(folder);
        FillProjects(folder);
    }

    private void UpdateCodexState(string? problem = null)
    {
        var connected = CodexAccount.IsConnected;
        var email = connected ? CodexAccount.Email : null;
        SetCodexStatus(problem ?? (!connected ? "nicht angemeldet" : email == null ? "angemeldet" : $"angemeldet ({email})"),
            ok: connected && problem == null);
        BtnCodexLogin.Content = connected ? "Neu anmelden" : "Mit ChatGPT anmelden";
        BtnCodexLogout.IsEnabled = connected;
        // Ein gesetztes Haekchen muss auch ohne gueltige Anmeldung wieder wegzunehmen sein.
        GermanRewriteCheck.IsEnabled = connected || GermanRewriteCheck.IsChecked == true;
        CodexModelBox.IsEnabled = connected;
        CodexEffortBox.IsEnabled = connected;
        UpdateProjectState();
    }

    private void SetCodexStatus(string text, bool ok)
    {
        CodexStatus.Text = text;
        CodexStatus.Foreground = new SolidColorBrush(ok ? Color.FromRgb(0x16, 0xA3, 0x4A) : Color.FromRgb(0xE5, 0x39, 0x35));
    }

    private async Task LoadCodexModelsAsync()
    {
        try
        {
            using var limit = CancellationTokenSource.CreateLinkedTokenSource(_codexClosed.Token);
            limit.CancelAfter(TimeSpan.FromSeconds(30));
            var models = await CodexAccount.GetModelsAsync(limit.Token);
            if (_codexClosed.IsCancellationRequested) return;
            var wanted = (CodexModelBox.SelectedItem as Choice)?.Id ?? GermanRewrite.DefaultModel;
            FillCodexModels(models, CodexAccount.PickModel(models, wanted).Id);
            if (!_codexLoggingIn) UpdateCodexState();
        }
        catch (Exception ex)
        {
            if (_codexClosed.IsCancellationRequested) return;
            DiagLog.Warn("Settings", "codex_models_failed", ("error", ex.Message));
            if (!_codexLoggingIn) UpdateCodexState("Modelle nicht geladen: " +
                (ex is OperationCanceledException ? "OpenAI antwortet nicht." : ex.Message));
        }
    }

    private void FillCodexModels(List<CodexModelInfo> models, string selectedId)
    {
        _codexFilling = true;
        _codexModels = models;
        CodexModelBox.Items.Clear();
        foreach (var model in models)
        {
            var choice = new Choice(model.Id, model.Name);
            CodexModelBox.Items.Add(choice);
            if (model.Id == selectedId) CodexModelBox.SelectedItem = choice;
        }
        _codexFilling = false;
        FillCodexEfforts();
    }

    private void FillCodexEfforts()
    {
        var model = _codexModels.FirstOrDefault(m => m.Id == (CodexModelBox.SelectedItem as Choice)?.Id);
        // Mehr als "sehr gruendlich" lohnt sich fuers Umformulieren nicht und dauert Minuten.
        var efforts = (model is { Efforts.Count: > 0 } ? model.Efforts : BasicEfforts)
            .Where(e => EffortLabel(e) != null).ToList();
        if (efforts.Count == 0) efforts = BasicEfforts.ToList();
        // Ohne geladene Liste die gespeicherte Stufe nicht verlieren.
        if (model is not { Efforts.Count: > 0 } && !efforts.Contains(_codexEffort) && EffortLabel(_codexEffort) != null)
            efforts.Add(_codexEffort);
        if (!efforts.Contains(_codexEffort))
            _codexEffort = efforts.Contains(GermanRewrite.DefaultEffort) ? GermanRewrite.DefaultEffort : efforts[0];

        _codexFilling = true;
        CodexEffortBox.Items.Clear();
        foreach (var effort in efforts)
        {
            var choice = new Choice(effort, EffortLabel(effort)!);
            CodexEffortBox.Items.Add(choice);
            if (effort == _codexEffort) CodexEffortBox.SelectedItem = choice;
        }
        _codexFilling = false;
    }

    private static string? EffortLabel(string effort) => effort switch
    {
        "minimal" => "Minimal — am schnellsten",
        "low" => "Niedrig — schnell (empfohlen)",
        "medium" => "Mittel",
        "high" => "Hoch — langsamer",
        "xhigh" => "Sehr hoch — deutlich langsamer",
        _ => null,
    };

    private async Task LoginCodexAsync()
    {
        _codexLoggingIn = true;
        BtnCodexLogin.IsEnabled = false;
        BtnCodexLogout.IsEnabled = false;
        string? problem = null;
        try
        {
            SetCodexStatus("Code wird geholt …", ok: true);
            var login = await CodexAccount.StartLoginAsync(_codexClosed.Token);
            CodexCodeBox.Text = login.UserCode;
            CodexCodePanel.Visibility = Visibility.Visible;
            try { Clipboard.SetText(login.UserCode); } catch { /* Zwischenablage belegt: der Code steht im Fenster */ }
            MoveAsideForBrowser();
            Process.Start(new ProcessStartInfo(CodexAccount.DeviceUrl) { UseShellExecute = true });
            SetCodexStatus("wartet auf deine Bestätigung im Browser …", ok: true);
            await CodexAccount.FinishLoginAsync(login, _codexClosed.Token);
            DiagLog.Info("Settings", "codex_login_ok");
        }
        catch (Exception ex)
        {
            if (_codexClosed.IsCancellationRequested) return;
            DiagLog.Error("Settings", "codex_login_failed", ex);
            problem = "Anmeldung fehlgeschlagen: " + ex.Message;
        }
        if (_codexClosed.IsCancellationRequested) return;
        _codexLoggingIn = false;
        CodexCodePanel.Visibility = Visibility.Collapsed;
        BtnCodexLogin.IsEnabled = true;
        UpdateCodexState(problem);
        if (problem == null) await LoadCodexModelsAsync();
    }

    private async Task LogoutCodexAsync()
    {
        try
        {
            await CodexAccount.LogoutAsync();
            // Ohne Konto wuerde sonst jedes Diktat einen Fehlerhinweis ausloesen.
            GermanRewriteCheck.IsChecked = false;
            GermanRewrite.Save(GermanRewrite.Load() with { Enabled = false });
            UpdateCodexState();
        }
        catch (Exception ex)
        {
            UpdateCodexState("Abmelden fehlgeschlagen: " + ex.Message);
        }
    }

    /// <summary>Der Dialog liegt immer vorn und wuerde die OpenAI-Seite verdecken: an den linken Bildschirmrand schieben.</summary>
    private void MoveAsideForBrowser()
    {
        var area = System.Windows.Forms.Screen.FromHandle(new WindowInteropHelper(this).Handle).WorkingArea;
        Left = area.Left / VisualTreeHelper.GetDpi(this).DpiScaleX + 12;
    }
}
