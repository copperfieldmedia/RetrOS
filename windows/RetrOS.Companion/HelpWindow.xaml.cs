using System.Diagnostics;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Media;

namespace RetrOS.Companion;

public partial class HelpWindow : Window
{
    private readonly HelpGuide guide = HelpGuide.Current;
    private readonly Action<string> openTool;
    private readonly Stack<string> history = new();
    private readonly bool persist;
    private bool setup, selecting;
    private int step;
    private string shown = "";

    public HelpWindow(bool startSetup, int initialStep, Action<string> openTool, bool persist = true)
    {
        InitializeComponent();
        this.openTool = openTool; this.persist = persist;
        setup = startSetup; step = Math.Clamp(initialStep, 0, guide.Setup.Length - 1);
        RefreshIndex(); ShowTopic(startSetup ? guide.Setup[step] : guide.Topics[0].Id);
        Loaded += (_, _) => { if (setup) Next.Focus(); else SearchBox.Focus(); };
    }
    private static Visibility Visible(bool show) => show ? Visibility.Visible : Visibility.Collapsed;
    private void RefreshIndex()
    {
        selecting = true;
        var items = setup && string.IsNullOrWhiteSpace(SearchBox.Text) ? guide.Setup.Select(guide.Topic).ToArray() : guide.Search(SearchBox.Text).ToArray();
        var view = new ListCollectionView(items);
        view.GroupDescriptions.Add(new PropertyGroupDescription(nameof(GuideTopic.Section)));
        Index.ItemsSource = view;
        Index.SelectedItem = items.FirstOrDefault(t => t.Id == shown);
        EmptyResults.Visibility = Visible(items.Length == 0); selecting = false;
    }
    private void SearchChanged(object sender, TextChangedEventArgs e) { if (Index != null && EmptyResults != null) RefreshIndex(); }
    private void SelectTopic(object sender, SelectionChangedEventArgs e) {
        if (selecting || Index.SelectedItem is not GuideTopic item || item.Id == shown) return;
        var position = Array.IndexOf(guide.Setup, item.Id);
        if (setup && position >= 0 && string.IsNullOrWhiteSpace(SearchBox.Text)) {
            history.Clear(); step = position; Save(step); ShowTopic(item.Id);
        } else Read(item.Id);
    }
    private void Read(string id) { if (shown.Length > 0) history.Push(shown); ShowTopic(id); }
    private void Save(int value) { if (persist) SetupProgress.Write(value); }
    private void ShowTopic(string id)
    {
        shown = id;
        var item = guide.Topic(id);
        bool inStep = setup && history.Count == 0;
        Heading.Text = setup ? "First-time setup" : "Help centre";
        Section.Text = inStep ? $"Step {step + 1} of {guide.Setup.Length}" : item.Section;
        ArticleTitle.Text = item.Title;
        Progress.Maximum = guide.Setup.Length; Progress.Value = step + 1; Progress.Visibility = Visible(inStep);
        Instructions.Children.Clear(); Links.Children.Clear(); Related.Children.Clear();
        int number = 0;
        foreach (var instruction in item.Steps) {
            var row = new DockPanel { Margin = new Thickness(0, 7, 0, 8) };
            var bullet = new TextBlock { Text = (++number).ToString(), MinWidth = 25, FontWeight = FontWeights.Bold };
            bullet.SetResourceReference(TextBlock.ForegroundProperty, "AccentText"); row.Children.Add(bullet);
            row.Children.Add(new TextBlock { Text = instruction, FontSize = 15, LineHeight = 22, TextWrapping = TextWrapping.Wrap }); Instructions.Children.Add(row);
        }
        foreach (var link in item.Links) AddLink(Links, link.Label, () => {
            if (!Uri.TryCreate(link.Url, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps) return;
            try { Process.Start(new ProcessStartInfo(uri.AbsoluteUri) { UseShellExecute = true }); }
            catch (System.ComponentModel.Win32Exception) { MessageBox.Show(this, uri.AbsoluteUri, "Open this address in a browser"); }
        });
        var tool = item.Id switch { "pair" => "Find consoles", "transfer" => "Transfer queue", "manage" or "accounts" or "backups" or "artwork" or "appearance" => "Manage console", _ => "" };
        if (tool.Length > 0) AddLink(Links, tool, () => { Hide(); openTool(tool); });
        foreach (var related in item.Related) AddLink(Related, guide.Topic(related).Title, () => Read(related));
        RelatedTitle.Visibility = Visible(item.Related.Length > 0);
        Back.Visibility = Visible(history.Count > 0); Back.Content = history.Count == 1 && setup ? "Back to setup" : "Previous article";
        Skip.Visibility = Visible(inStep); Prev.Visibility = Visible(inStep && step > 0);
        Next.Visibility = Visible(inStep || !setup); Next.Content = inStep ? (step + 1 == guide.Setup.Length ? "Finish setup" : "Next") : "Close";
        Replay.Visibility = Visible(!setup);
        Replay.Content = step > 0 ? "Resume setup" : "Setup guide";
        selecting = true; Index.SelectedItem = Index.Items.OfType<GuideTopic>().FirstOrDefault(t => t.Id == id);
        if (Index.SelectedItem != null) Index.ScrollIntoView(Index.SelectedItem); selecting = false;
        ArticleScroll.ScrollToTop();
    }
    private static void AddLink(Panel panel, string label, Action click) {
        var button = new Button { Content = label, Padding = new Thickness(11, 5, 11, 5), MinHeight = 34, Margin = new Thickness(0, 0, 6, 6) };
        AutomationProperties.SetName(button, label); button.Click += (_, _) => click(); panel.Children.Add(button);
    }
    private void EnterSetup(object sender, RoutedEventArgs e) { setup = true; history.Clear(); SearchBox.Clear(); RefreshIndex(); Save(step); ShowTopic(guide.Setup[step]); }
    private void Advance(object sender, RoutedEventArgs e) {
        if (!setup || step == guide.Setup.Length - 1) { Finish(sender, e); return; }
        Save(++step); ShowTopic(guide.Setup[step]); Next.Focus();
    }
    private void Previous(object sender, RoutedEventArgs e) { if (step == 0) return; Save(--step); ShowTopic(guide.Setup[step]); }
    private void ReturnToGuide(object sender, RoutedEventArgs e) {
        if (!history.TryPop(out var id)) return;
        if (setup && history.Count == 0) SearchBox.Clear();
        ShowTopic(id);
    }
    private void Finish(object sender, RoutedEventArgs e) { if (setup) Save(-1); Close(); }
    private void KeyPressed(object sender, KeyEventArgs e) {
        if (e.Key != Key.Escape) return;
        if (history.Count > 0) ReturnToGuide(this, e); else Close();
        e.Handled = true;
    }
}
