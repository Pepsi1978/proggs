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

        UpdateCodexState();
        if (CodexAccount.IsConnected) _ = LoadCodexModelsAsync();
    }

    private void SaveGermanRewrite()
    {
        try
        {
            GermanRewrite.Save(new GermanRewrite.Settings(
                GermanRewriteCheck.IsChecked == true,
                (CodexModelBox.SelectedItem as Choice)?.Id ?? GermanRewrite.DefaultModel,
                _codexEffort));
        }
        catch (Exception ex)
        {
            MessageBox.Show($"Die Einstellung für gutes Deutsch konnte nicht gespeichert werden: {ex.Message}",
                "Hinweis", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private void UpdateCodexState(string? problem = null)
    {
        var connected = CodexAccount.IsConnected;
        var email = connected ? CodexAccount.Email : null;
        SetCodexStatus(problem ?? (!connected ? "nicht angemeldet" : email == null ? "angemeldet" : $"angemeldet ({email})"),
            ok: connected && problem == null);
        BtnCodexLogin.Content = connected ? "Neu anmelden" : "Mit ChatGPT anmelden";
        BtnCodexLogout.IsEnabled = connected;
        GermanRewriteCheck.IsEnabled = connected;
        CodexModelBox.IsEnabled = connected;
        CodexEffortBox.IsEnabled = connected;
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
            if (models.Count == 0) throw new CodexException("Für dieses Konto liefert OpenAI keine Modelle.");

            var wanted = (CodexModelBox.SelectedItem as Choice)?.Id ?? GermanRewrite.DefaultModel;
            // Ist das gewaehlte Modell abgeloest, rueckt der Nachfolger derselben Reihe nach.
            var family = CodexAccount.SplitId(wanted).Family;
            var match = models.FirstOrDefault(m => m.Id == wanted)
                ?? models.FirstOrDefault(m => CodexAccount.SplitId(m.Id).Family == family)
                ?? models[0];
            FillCodexModels(models, match.Id);
            UpdateCodexState();
        }
        catch (Exception ex)
        {
            if (_codexClosed.IsCancellationRequested) return;
            DiagLog.Warn("Settings", "codex_models_failed", ("error", ex.Message));
            UpdateCodexState("Modelle nicht geladen: " +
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
