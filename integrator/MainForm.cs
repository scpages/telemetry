using System.Drawing;
using System.Globalization;
using System.Windows.Forms;
using Integrator.Telemetry;

namespace Integrator;

/// <summary>The status + settings window. Sections live on tabs so nothing scrolls.</summary>
internal sealed class MainForm : Form
{
    private readonly TrayApp _tray;

    // status indicators
    private readonly Label _dotGame = Dot(), _dotTele = Dot(), _dotSchema = Dot();
    private readonly Label _lblGame = new(), _lblTele = new(), _lblSchema = new();
    private readonly Label _lblGamePath = new() { AutoSize = true, ForeColor = Theme.Muted, MaximumSize = new Size(560, 0), Margin = new Padding(22, 0, 0, 6), Visible = false };
    private readonly Label _lblTeleEndpoint = new() { AutoSize = true, ForeColor = Theme.Muted, MaximumSize = new Size(560, 0), Margin = new Padding(22, 0, 0, 6), Visible = false };
    private readonly Label _lblSchemaErr = new() { AutoSize = true, ForeColor = Theme.Red, MaximumSize = new Size(560, 0), Margin = new Padding(22, 0, 0, 6), Visible = false };
    private readonly Label _lblSchemaSrc = new() { AutoSize = true, ForeColor = Theme.Muted, MaximumSize = new Size(560, 0), Margin = new Padding(22, 0, 0, 6), Visible = false };

    // settings
    private readonly TextBox _url = new();
    private readonly CheckBox _ssl = new() { Text = "Verify TLS certificate", AutoSize = true };
    private readonly ComboBox _auth = new() { DropDownStyle = ComboBoxStyle.DropDownList, Width = 120 };
    private readonly TextBox _token = new();
    private readonly TextBox _source = new();
    private readonly TextBox _passphrase = new();
    private readonly TextBox _interval = new() { Width = 70 };
    private readonly TextBox _schemaPath = new();
    private readonly Label _testResult = new() { AutoSize = true, MaximumSize = new Size(560, 0) };

    // controls
    private readonly Button _startStop = new() { Width = 120, Height = 32 };
    private readonly Button _btnPull    = new() { Text = "Pull now",                    Width = 120, Height = 30, Enabled = false };
    private readonly Button _btnData    = new() { Text = "Show latest telemetry data",  Width = 210, Height = 30, Enabled = false };
    private readonly Button _btnActions = new() { Text = "Show actions",                Width = 140, Height = 30, Enabled = false };
    private readonly CheckBox _send = new() { Text = "Send data to the server (upload)", AutoSize = true };

    // local server
    private readonly CheckBox _localOn = new() { Text = "Expose latest frame over local HTTP (no auth)", AutoSize = true };
    private readonly TextBox _localBind = new();
    private readonly TextBox _localPort = new() { Width = 70 };
    private readonly List<Button> _openBtns = new();

    // save-to-file destination
    private readonly CheckBox _fileOn = new() { AutoSize = true };
    private readonly TextBox _filePath = new();

    // event log settings
    private readonly CheckBox _logOn = new() { AutoSize = true };
    private readonly TextBox _logPath = new();
    private readonly TextBox _logMaxMb = new() { Width = 60 };


    // tabs
    private readonly FlowLayoutPanel _nav = new() { Dock = DockStyle.Left, Width = 150, FlowDirection = FlowDirection.TopDown, WrapContents = false, Padding = new Padding(8, 10, 8, 8), AutoScroll = true };
    private readonly Panel _host = new() { Dock = DockStyle.Fill };
    private readonly List<(Button btn, Control page)> _tabs = new();

    private bool _loading;
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 1000 };

    public MainForm(TrayApp tray, AppConfig cfg)
    {
        _tray = tray;
        Text = $"SCTelemetry Integrator v{AppCore.Version}";
        StartPosition = FormStartPosition.CenterScreen;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        ClientSize = new Size(720, 520);
        BackColor = Theme.Bg;
        if (AppCore.AppIcon is { } appIcon) Icon = appIcon;

        _auth.Items.AddRange(new object[] { "None", "Bearer" });

        var root = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 1, RowCount = 2, BackColor = Theme.Bg };
        root.RowStyles.Add(new RowStyle(SizeType.AutoSize));
        root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        var header = Header();
        var body = new Panel { Dock = DockStyle.Fill };
        body.Controls.Add(_host);   // fill — added first so it takes the space left of the sidebar
        body.Controls.Add(_nav);    // left sidebar
        root.Controls.Add(header, 0, 0);
        root.Controls.Add(body, 0, 1);
        Controls.Add(root);

        AddTab("Status", StatusPage());
        AddTab("Telemetry", TelemetryPage());
        AddTab("Metadata", MetadataPage());
        AddTab("Upload", DestinationPage());
        AddTab("Local server", LocalServerPage());
        AddTab("File", FilePage());
        AddTab("Log", LogPage());
        AddTab("About", AboutPage());

        LoadFrom(cfg);
        Theme.Apply(this);

        // Theme.Apply paints every panel with the card colour; keep the chrome on Bg
        // and only the content host as the lighter "card".
        root.BackColor = Theme.Bg;
        header.BackColor = Theme.Bg;
        body.BackColor = Theme.Bg;
        _nav.BackColor = Theme.Bg;
        _host.BackColor = Theme.Panel;
        Select(_tabs[0].btn.Text);

        _auth.SelectedIndexChanged += (_, _) => _token.Enabled = _auth.SelectedIndex == 1;

        // destination enable toggles (live — no restart needed)
        _send.CheckedChanged += (_, _) => { if (!_loading) _tray.SetSendData(_send.Checked); };
        _localOn.CheckedChanged += (_, _) => { if (!_loading) { _tray.SetLocal(_localOn.Checked, _localBind.Text.Trim(), ParsePort()); Refresh_(); } };
        _fileOn.CheckedChanged += (_, _) => { if (!_loading) { _tray.SetFile(_fileOn.Checked, _filePath.Text.Trim()); Refresh_(); } };
        _logOn.CheckedChanged += (_, _) => { if (!_loading) SaveLog(); };

        _timer.Tick += (_, _) => Refresh_();
        _timer.Start();
        Refresh_();
    }

    // ---- tab plumbing ----

    private void AddTab(string name, Control page)
    {
        page.Dock = DockStyle.Fill;
        _host.Controls.Add(page);

        var b = new Button
        {
            Text = name, Width = 130, Height = 34,
            TextAlign = ContentAlignment.MiddleLeft, Padding = new Padding(12, 0, 0, 0),
            FlatStyle = FlatStyle.Flat, Margin = new Padding(0, 0, 0, 2),
            Font = new Font("Segoe UI", 9.5f), TabStop = false,
        };
        b.FlatAppearance.BorderSize = 0;
        b.Click += (_, _) => Select(name);
        _nav.Controls.Add(b);
        _tabs.Add((b, page));
    }

    private void Select(string name)
    {
        foreach (var (btn, page) in _tabs)
        {
            bool on = btn.Text == name;
            page.Visible = on;
            if (on) page.BringToFront();
            btn.BackColor = on ? Theme.Panel : Theme.Bg;
            btn.ForeColor = on ? Theme.Accent : Theme.Muted;
            btn.Font = new Font("Segoe UI", 9.5f, on ? FontStyle.Bold : FontStyle.Regular);
        }
    }

    // ---- pages ----

    private Control Header()
    {
        var logo = new Label { Text = "SCTELEMETRY", AutoSize = true, ForeColor = Theme.Accent, Font = new Font("Segoe UI", 14, FontStyle.Bold), Margin = new Padding(2, 2, 0, 0), Tag = "keep" };
        var sub = new Label { Text = "Integrator · Telemetry collector for Star Citizen", AutoSize = true, ForeColor = Theme.Muted, Margin = new Padding(3, 0, 0, 8), Tag = "keep" };
        var p = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, Dock = DockStyle.Top, WrapContents = false, Padding = new Padding(12, 10, 0, 0) };
        p.Controls.Add(logo); p.Controls.Add(sub);
        return p;
    }

    private Control StatusPage()
    {
        var g = Page();
        Full(g, StatusLine(_dotGame, _lblGame));
        Full(g, _lblGamePath);
        Full(g, StatusLine(_dotSchema, _lblSchema));
        Full(g, _lblSchemaSrc);
        Full(g, _lblSchemaErr);
        Full(g, StatusLine(_dotTele, _lblTele));
        Full(g, _lblTeleEndpoint);

        _startStop.Click += (_, _) => { _tray.ToggleRun(); Refresh_(); };
        Full(g, Spacer(6));
        _startStop.Margin = new Padding(0, 4, 0, 0);
        Full(g, _startStop);   // "Open in browser" lives on the Local server tab, where it has context

        // Live actions — enabled only once telemetry is actually flowing (see Refresh_).
        _btnPull.Click += async (_, _) => await OnForcePull(_btnPull);
        _btnData.Click += async (_, _) => await OnShowData();
        _btnActions.Click += async (_, _) => await OnShowActions(_btnActions);
        var actions = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 8, 0, 4), WrapContents = false };
        actions.Controls.Add(_btnPull); actions.Controls.Add(_btnData); actions.Controls.Add(_btnActions);
        Full(g, actions);
        return g;
    }

    private Control MetadataPage()
    {
        var g = Page();
        Full(g, PageDesc("The telemetry schema (protobuf metadata) turns the game's raw frames into named "
            + "fields; it is read from StarCitizen.exe by default (status on the Status tab). Point to a "
            + ".protoset file to load it by hand (e.g. if a patch breaks exe extraction); Export saves the "
            + "current exe's schema so you can reuse it later."));
        _schemaPath.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        Labeled(g, "Schema file", _schemaPath);
        var browse = new Button { Text = "Browse…", Width = 90, Height = 26 };
        browse.Click += (_, _) => BrowseSchema();
        var export = new Button { Text = "Export from exe…", Width = 150, Height = 26 };
        export.Click += (_, _) => ExportSchema();
        var schemaBtns = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 0, 0, 4), WrapContents = false };
        schemaBtns.Controls.Add(browse); schemaBtns.Controls.Add(export);
        Full(g, schemaBtns);
        return g;
    }

    private Control DestinationPage()
    {
        var g = Page();
        Full(g, PageDesc("Configure HTTP endpoint where to send game data collected from the telemetry."));
        _send.Text = "Enable upload";
        Full(g, _send);
        Full(g, Spacer(4));
        _url.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        _token.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        Labeled(g, "Upload URL", _url);
        Full(g, _ssl);
        Labeled(g, "Authorization", _auth);
        Labeled(g, "Token", _token);

        var test = new Button { Text = "Test server + credentials", Width = 200, Height = 28 };
        test.Click += async (_, _) => await OnTest();
        var save = new Button { Text = "Save", Width = 90, Height = 28 };
        save.Click += (_, _) => OnSave();
        var buttons = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 8, 0, 4) };
        buttons.Controls.Add(save); buttons.Controls.Add(test);
        Full(g, buttons);
        Full(g, _testResult);
        return g;
    }

    private Control TelemetryPage()
    {
        var g = Page();
        Full(g, PageDesc("Star Citizen's local telemetry endpoint (ip:port), used exactly as set. "
            + "Default is 2942; PTU typically on 50051 — set the one you play."));
        _source.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        _passphrase.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        _passphrase.UseSystemPasswordChar = true;
        Labeled(g, "Game source", _source);
        Labeled(g, "Passphrase", _passphrase);
        Labeled(g, "Interval (s)", _interval);

        var set = new Button { Text = "Set", Width = 90, Height = 28 };
        set.Click += (_, _) => OnSave();
        Full(g, set);
        return g;
    }

    private Control LocalServerPage()
    {
        var g = Page();
        Full(g, PageDesc("Start a minimalistic local HTTP server for integrations with components working as HTTP clients."));
        _localOn.Text = "Enable local HTTP server";
        Full(g, _localOn);
        Full(g, Spacer(4));
        _localBind.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        Labeled(g, "Bind address", _localBind);
        Labeled(g, "Port", _localPort);
        Full(g, Spacer(4));
        Full(g, MakeOpenBtn());
        return g;
    }

    private Control FilePage()
    {
        var g = Page();
        Full(g, PageDesc("Save latest data from the telemetry into a local file."));
        _fileOn.Text = "Enable save to file";
        Full(g, _fileOn);
        Full(g, Spacer(4));
        _filePath.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        Labeled(g, "File path", _filePath);

        var save = new Button { Text = "Set", Width = 90, Height = 28 };
        save.Click += (_, _) => _tray.SetFile(_fileOn.Checked, _filePath.Text.Trim());
        var browse = new Button { Text = "Browse…", Width = 100, Height = 28 };
        browse.Click += (_, _) => BrowseFile();
        var buttons = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 8, 0, 4) };
        buttons.Controls.Add(save); buttons.Controls.Add(browse);
        Full(g, buttons);
        return g;
    }

    private void BrowseFile()
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Save telemetry to",
            Filter = "JSON|*.json|All files|*.*",
            FileName = _filePath.Text.Trim().Length > 0 ? Path.GetFileName(_filePath.Text.Trim()) : "telemetry.json",
            OverwritePrompt = false,
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;
        _filePath.Text = dlg.FileName;
        if (!_loading) _tray.SetFile(_fileOn.Checked, _filePath.Text.Trim());
    }

    private void BrowseSchema()
    {
        using var dlg = new OpenFileDialog
        {
            Title = "Load telemetry schema (.protoset)",
            Filter = "Protoset|*.protoset;*.bin|All files|*.*",
            FileName = Path.GetFileName(_schemaPath.Text.Trim()),
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;
        _schemaPath.Text = dlg.FileName;
        if (!_loading) OnSave();
    }

    private void ExportSchema()
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Export telemetry schema",
            Filter = "Protoset|*.protoset|All files|*.*",
            FileName = "telemetry.protoset",
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;
        try
        {
            AppCore.ExportSchema(_tray.Config, dlg.FileName);
            MessageBox.Show(this, "Schema exported to:\n" + dlg.FileName, "Export schema", MessageBoxButtons.OK, MessageBoxIcon.Information);
        }
        catch (Exception e)
        {
            MessageBox.Show(this, e.Message, "Export schema", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
    }

    private Control LogPage()
    {
        var g = Page();
        Full(g, PageDesc("Record all interactions and traffic to a JSON based log file. Useful for debugging."));
        _logOn.Text = "Enable event log";
        Full(g, _logOn);
        _logPath.Anchor = AnchorStyles.Left | AnchorStyles.Right;
        Labeled(g, "Log file path", _logPath);
        Labeled(g, "Max size (MB)", _logMaxMb);

        var save = new Button { Text = "Save", Width = 90, Height = 28 };
        save.Click += (_, _) => SaveLog();
        var browse = new Button { Text = "Browse…", Width = 100, Height = 28 };
        browse.Click += (_, _) => BrowseLog();
        var buttons = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 8, 0, 4) };
        buttons.Controls.Add(save); buttons.Controls.Add(browse);
        Full(g, buttons);
        return g;
    }

    private void SaveLog()
    {
        int maxMb = int.TryParse(_logMaxMb.Text.Trim(), out var m) && m > 0 ? m : 10;
        _tray.SetEventLog(_logOn.Checked, _logPath.Text.Trim(), maxMb);
    }

    private void BrowseLog()
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Event log file",
            Filter = "JSON Lines|*.jsonl|All files|*.*",
            FileName = _logPath.Text.Trim().Length > 0 ? Path.GetFileName(_logPath.Text.Trim()) : "events.jsonl",
            OverwritePrompt = false,
        };
        if (dlg.ShowDialog(this) != DialogResult.OK) return;
        _logPath.Text = dlg.FileName;
        SaveLog();
    }

    private Control AboutPage()
    {
        var g = Page();
        Full(g, new Label { Text = "SCTELEMETRY Integrator", AutoSize = true, ForeColor = Theme.Accent, Font = new Font("Segoe UI", 12, FontStyle.Bold), Margin = new Padding(0, 0, 0, 4), Tag = "keep" });
        Full(g, new Label { Text = "Reads Star Citizen's local gRPC telemetry, decodes it to readable JSON\nand uploads it (and/or serves it locally). Zero dependencies.", AutoSize = true, ForeColor = Theme.Text, MaximumSize = new Size(560, 0) });
        Full(g, Spacer(8));
        Full(g, new Label { Text = $"Version {AppCore.Version}", AutoSize = true, ForeColor = Theme.Muted, Tag = "keep" });
        var link = new LinkLabel { Text = AppCore.Repo, AutoSize = true };
        link.LinkClicked += (_, _) => OpenUrl(AppCore.Repo);
        Full(g, link);
        return g;
    }

    private int ParsePort() => int.TryParse(_localPort.Text.Trim(), out var p) && p is > 0 and < 65536 ? p : 8080;

    /// <summary>A browsable URL for the running local server (wildcard binds → localhost).</summary>
    private string LocalUrl()
    {
        string bind = _tray.Config.LocalBind;
        string host = string.IsNullOrWhiteSpace(bind) || bind is "0.0.0.0" or "*" or "+" ? "127.0.0.1" : bind;
        return $"http://{host}:{_tray.Config.LocalPort}/";
    }

    // ---- layout helpers ----

    private Button MakeOpenBtn()
    {
        var b = new Button { Text = "Open in browser", Width = 150, Height = 28, Enabled = false };
        b.Click += (_, _) => OpenUrl(LocalUrl());
        _openBtns.Add(b);
        return b;
    }

    private static Label PageDesc(string text) => new()
    {
        Text = text, AutoSize = true, ForeColor = Theme.Muted,
        MaximumSize = new Size(560, 0), Margin = new Padding(0, 0, 0, 8), Tag = "keep",
    };

    private static Label Dot() => new() { Text = "●", AutoSize = true, Font = new Font("Segoe UI", 11), ForeColor = Theme.Grey, Margin = new Padding(0, 2, 6, 2) };

    private static Control StatusLine(Label dot, Label text)
    {
        text.AutoSize = true; text.Margin = new Padding(0, 2, 0, 2);
        var row = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 2, 0, 2), WrapContents = false };
        row.Controls.Add(dot); row.Controls.Add(text);
        return row;
    }

    private static Control Spacer(int h) => new Label { Text = "", AutoSize = false, Height = h, Width = 1, Margin = new Padding(0) };

    private static TableLayoutPanel Page()
    {
        var g = new TableLayoutPanel { Dock = DockStyle.Fill, ColumnCount = 2, BackColor = Theme.Panel, Padding = new Padding(16, 14, 16, 14), AutoScroll = false };
        g.ColumnStyles.Add(new ColumnStyle(SizeType.AutoSize));
        g.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        return g;
    }

    private static void Labeled(TableLayoutPanel g, string label, Control field)
    {
        g.Controls.Add(new Label { Text = label, AutoSize = true, Margin = new Padding(0, 7, 12, 6), ForeColor = Theme.Text });
        field.Margin = new Padding(0, 4, 0, 4);
        g.Controls.Add(field);
    }

    private static void Full(TableLayoutPanel g, Control c)
    {
        if (c.Margin == new Padding(3)) c.Margin = new Padding(0, 5, 0, 5);  // default -> tidy
        g.Controls.Add(c);
        g.SetColumnSpan(c, 2);
    }

    private void LoadFrom(AppConfig cfg)
    {
        _loading = true;
        _url.Text = cfg.Url;
        _ssl.Checked = cfg.UrlSslVerify;
        _auth.SelectedIndex = cfg.UseBearer ? 1 : 0;
        _token.Text = cfg.Token;
        _token.Enabled = cfg.UseBearer;
        _source.Text = cfg.Source;
        _passphrase.Text = cfg.Passphrase;
        _interval.Text = cfg.IntervalSeconds.ToString(CultureInfo.InvariantCulture);
        _schemaPath.Text = cfg.SchemaPath;
        _send.Checked = cfg.SendData;
        _localOn.Checked = cfg.LocalServerEnabled;
        _localBind.Text = cfg.LocalBind;
        _localPort.Text = cfg.LocalPort.ToString(CultureInfo.InvariantCulture);
        _fileOn.Checked = cfg.SaveToFile;
        _filePath.Text = cfg.FilePath;
        _logOn.Checked = cfg.EventLogEnabled;
        _logPath.Text = cfg.EventLogPath;
        _logMaxMb.Text = cfg.EventLogMaxMb.ToString(CultureInfo.InvariantCulture);
        _loading = false;
    }

    private AppConfig? ReadInto()
    {
        if (!double.TryParse(_interval.Text.Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out var secs) || secs <= 0)
        {
            MessageBox.Show(this, "Interval must be a number greater than 0.", "Settings", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return null;
        }
        if (_url.Text.Trim().Length == 0)
        {
            MessageBox.Show(this, "Upload URL is required.", "Settings", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return null;
        }
        return new AppConfig
        {
            Url = _url.Text.Trim(),
            UrlSslVerify = _ssl.Checked,
            UseBearer = _auth.SelectedIndex == 1,
            Token = _token.Text.Trim(),
            Source = _source.Text.Trim().Length > 0 ? _source.Text.Trim() : "127.0.0.1:2942",
            Passphrase = _passphrase.Text.Trim(),
            ExePath = _tray.Config.ExePath,            // not on the form — keep any hand-set path
            SchemaPath = _schemaPath.Text.Trim(),
            IntervalSeconds = secs,
            SendData = _send.Checked,
            LocalServerEnabled = _localOn.Checked,
            LocalBind = _localBind.Text.Trim().Length > 0 ? _localBind.Text.Trim() : "127.0.0.1",
            LocalPort = ParsePort(),
            SaveToFile = _fileOn.Checked,
            FilePath = _filePath.Text.Trim(),
            EventLogEnabled = _logOn.Checked,
            EventLogPath = _logPath.Text.Trim(),
            EventLogMaxMb = int.TryParse(_logMaxMb.Text.Trim(), out var logMb) && logMb > 0 ? logMb : 10,
        };
    }

    private void OnSave()
    {
        var cfg = ReadInto();
        if (cfg == null) return;
        _tray.ApplyConfig(cfg);
    }

    private async Task OnTest()
    {
        var cfg = ReadInto();
        if (cfg == null) return;
        _testResult.ForeColor = Theme.Muted;
        _testResult.Text = "testing…";
        try
        {
            TestResult r = await ServerTester.RunAsync(cfg.Url, cfg.UrlSslVerify, cfg.EffectiveToken, CancellationToken.None);
            string creds = r.CredsOk == null ? (cfg.UseBearer ? $"credentials: {r.Creds}" : "no token to test") : (r.CredsOk.Value ? "credentials: accepted" : $"credentials: {r.Creds}");
            _testResult.ForeColor = r.ServerUp && r.CredsOk != false ? Theme.Green : Theme.Red;
            _testResult.Text = $"Server {r.Server}\n{creds}";
        }
        catch (Exception e) { _testResult.ForeColor = Theme.Red; _testResult.Text = e.Message; }
    }

    private async Task OnForcePull(Button btn)
    {
        Worker? w = _tray.CurrentWorker;
        if (w == null) { return; }
        btn.Enabled = false;
        try { await w.ForcePullAsync(CancellationToken.None, "UI pull"); }
        catch (Exception e) { MessageBox.Show(this, e.Message, "Pull failed", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
        finally { btn.Enabled = true; }
    }

    private async Task OnShowData()
    {
        Worker? w = _tray.CurrentWorker;
        if (w == null) { MessageBox.Show(this, "Not started yet.", "Latest data"); return; }
        if (!w.GameRunning) { MessageBox.Show(this, "The game is not running.", "Latest data"); return; }
        try
        {
            var (raw, processed) = await w.CaptureAsync(CancellationToken.None);
            using var f = new DataForm(raw, processed);
            f.ShowDialog(this);
        }
        catch (Exception e) { MessageBox.Show(this, e.Message, "Latest data", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
    }

    private async Task OnShowActions(Button btn)
    {
        Worker? w = _tray.CurrentWorker;
        if (w == null) { MessageBox.Show(this, "Not started yet.", "Actions"); return; }
        if (!w.GameRunning) { MessageBox.Show(this, "The game is not running.", "Actions"); return; }
        btn.Enabled = false;
        try
        {
            string json = await w.ListActionsJsonAsync(CancellationToken.None);
            using var f = DataForm.SinglePane("Triggerable actions", json);
            f.ShowDialog(this);
        }
        catch (Exception e) { MessageBox.Show(this, e.Message, "Actions", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
        finally { btn.Enabled = true; }
    }

    private void Refresh_()
    {
        Worker? w = _tray.CurrentWorker;
        _startStop.Text = w != null ? "■  Stop" : "▶  Start";

        if (w == null)   // stopped: the worker is torn down, so nothing is probed
        {
            Stopped(_dotGame, _lblGame, "Game running");
            Stopped(_dotSchema, _lblSchema, "Telemetry metadata");
            Stopped(_dotTele, _lblTele, "Game telemetry (gRPC)");
            _lblGamePath.Visible = false;
            _lblSchemaErr.Visible = false;
            _lblSchemaSrc.Visible = false;
            _lblTeleEndpoint.Visible = false;
            foreach (var b in _openBtns) b.Enabled = _tray.Local.Running;
            _btnPull.Enabled = _btnData.Enabled = _btnActions.Enabled = false;
            _tray.UpdateIcon();
            return;
        }

        Set(_dotGame, _lblGame, "Game running", w.GameRunning, "yes", "no");
        if (w.GameRunning)
        {
            _lblGamePath.Visible = true;
            _lblGamePath.Text = w.GameExePath is { Length: > 0 } p
                ? p
                : "binary not found — set 'exe' in config.ini";
        }
        else _lblGamePath.Visible = false;

        Set(_dotSchema, _lblSchema, "Telemetry metadata", w.SchemaLoaded, "loaded", "not loaded", neutralWhenGameOff: true, gameOn: w.GameRunning);
        if (w.SchemaLoaded && w.SchemaSource is { Length: > 0 } src)
        {
            _lblSchemaSrc.Visible = true;
            _lblSchemaSrc.Text = src;
        }
        else _lblSchemaSrc.Visible = false;
        if (w.GameRunning && !w.SchemaLoaded && w.LastError is { } err && err.StartsWith("schema:", StringComparison.Ordinal))
        {
            _lblSchemaErr.Visible = true;
            _lblSchemaErr.Text = err;
        }
        else _lblSchemaErr.Visible = false;

        Set(_dotTele, _lblTele, "Game telemetry (gRPC)", w.TelemetryUp, "connected", w.GameRunning ? "down" : "idle", neutralWhenGameOff: true, gameOn: w.GameRunning);
        if (w.TelemetryUp)
        {
            _lblTeleEndpoint.Visible = true;
            _lblTeleEndpoint.Text = w.TelemetryEndpoint;
        }
        else _lblTeleEndpoint.Visible = false;

        bool open = _tray.Local.Running;
        foreach (var b in _openBtns) b.Enabled = open;

        bool grpcUp = w.TelemetryUp;
        _btnPull.Enabled = grpcUp;
        _btnData.Enabled = grpcUp;
        _btnActions.Enabled = grpcUp;

        _tray.UpdateIcon();
    }

    private static void Stopped(Label dot, Label text, string caption)
    {
        dot.ForeColor = Theme.Grey;
        text.Text = $"{caption}: stopped";
        text.ForeColor = Theme.Muted;
    }

    private static void Set(Label dot, Label text, string caption, bool ok, string okWord, string badWord, bool neutralWhenGameOff = false, bool gameOn = true)
    {
        if (neutralWhenGameOff && !gameOn) { dot.ForeColor = Theme.Grey; text.Text = $"{caption}: idle"; text.ForeColor = Theme.Muted; return; }
        dot.ForeColor = ok ? Theme.Green : Theme.Red;
        text.Text = $"{caption}: {(ok ? okWord : badWord)}";
        text.ForeColor = Theme.Text;
    }

    public static void OpenUrl(string url)
    {
        try { System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true }); } catch { }
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        // Hide to tray instead of exiting, unless the app is really shutting down.
        if (e.CloseReason == CloseReason.UserClosing && !_tray.Exiting)
        {
            e.Cancel = true;
            Hide();
            return;
        }
        _timer.Stop();
        base.OnFormClosing(e);
    }
}
