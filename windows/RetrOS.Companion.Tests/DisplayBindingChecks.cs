using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Media;
using RetrOS.Companion;

static class DisplayBindingChecks
{
    // Exercise compiled production templates and routed drop handlers in an isolated STA.
    // No window is shown and the app's startup/discovery loop is never run.
    public static Task Run(Action? extraChecks=null)
    {
        var finished = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var worker = new Thread(() =>
        {
            App? app = null;
            try
            {
                app = new App();
                app.InitializeComponent();
                var first = new Device("Synthetic console", "192.0.2.5", 43822, new string('a', 64));
                var second = new Device(new string('W', 80), "192.0.2.6", 43822, new string('b', 64));
                var combo = new ComboBox
                {
                    Style = (Style)app.Resources[typeof(ComboBox)],
                    DisplayMemberPath = nameof(Device.Label),
                    ItemsSource = new[] { first, second },
                    SelectedIndex = 0,
                    Width = 240
                };
                Layout(combo);
                Check(SelectedText(combo) == first.Label, "compiled ComboBox template respects DisplayMemberPath instead of displaying the Device record");

                combo.DisplayMemberPath = "";
                combo.ItemTemplate = (DataTemplate)app.Resources["DeviceLabelTemplate"];
                combo.SelectedIndex = 1;
                Layout(combo);
                var label = Descendants<TextBlock>(SelectionPresenter(combo)).Single();
                Check(label.Text == second.Label && label.TextWrapping == TextWrapping.NoWrap && label.TextTrimming == TextTrimming.CharacterEllipsis && combo.DesiredSize.Height <= 44,
                    "long console names use the actual single-line label template within the 44-pixel selector");

                combo.SelectedIndex = 0;
                Layout(combo);
                Check(SelectedText(combo) == first.Label && app.Windows.Count == 0,
                    "selected-console label updates when selection changes without opening an application window");

                var send = new Button
                {
                    Style = (Style)app.Resources[typeof(Button)], Content = "Send to console →",
                    Foreground = new SolidColorBrush(Color.FromRgb(7, 16, 26)), Background = (Brush)app.Resources["Accent"], Width = 240
                };
                Layout(send);
                var sendInk = ((SolidColorBrush)Descendants<TextBlock>(send).Single().Foreground).Color;
                Check(sendInk == Color.FromRgb(7, 16, 26) && Contrast(sendInk, ((SolidColorBrush)send.Background).Color) >= 4.5,
                    "rendered primary-button label respects dark foreground and meets 4.5:1 text contrast");
                send.ClearValue(Control.ForegroundProperty);
                Layout(send);
                Check(((SolidColorBrush)Descendants<TextBlock>(send).Single().Foreground).Color == Color.FromRgb(240, 247, 255),
                    "button label follows subsequent foreground changes instead of retaining the accent-button ink");

                var deviceItem = new ComboBoxItem { Style = (Style)app.Resources["DeviceItemStyle"], DataContext = first, Content = first };
                Layout(deviceItem);
                Check(AutomationProperties.GetName(deviceItem) == first.Label,
                    "compiled device-container style exposes a readable UI Automation label instead of the record dump");
                var fixturePath = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "retros-uia-" + Guid.NewGuid() + ".nes");
                try
                {
                    System.IO.File.WriteAllBytes(fixturePath, [1, 2, 3]);
                    var file = new QueueFile(fixturePath, "NES/Fixture.nes");
                    var queueItem = new ListBoxItem { Style = (Style)app.Resources["QueueItemStyle"], DataContext = file, Content = file };
                    Layout(queueItem);
                    Check(AutomationProperties.GetName(queueItem) == file.Title && AutomationProperties.GetHelpText(queueItem) == file.RelativePath,
                        "compiled queue-container style exposes filename and destination to UI Automation");
                }
                finally { System.IO.File.Delete(fixturePath); }
                FolderDropChecks.Run();
                HelpGuideChecks.Run();
                extraChecks?.Invoke();
                finished.SetResult();
            }
            catch (Exception error) { finished.SetException(error); }
            finally { app?.Shutdown(); }
        }) { IsBackground = true };
        worker.SetApartmentState(ApartmentState.STA);
        worker.Start();
        return finished.Task;
    }

    static void Layout(FrameworkElement control)
    {
        control.ApplyTemplate();
        control.Measure(new Size(240, double.PositiveInfinity));
        control.Arrange(new Rect(new Point(), control.DesiredSize));
        control.UpdateLayout();
    }

    static double Contrast(Color first, Color second)
    {
        static double Channel(byte value) { var n = value / 255d; return n <= .04045 ? n / 12.92 : Math.Pow((n + .055) / 1.055, 2.4); }
        static double Luminance(Color value) => .2126 * Channel(value.R) + .7152 * Channel(value.G) + .0722 * Channel(value.B);
        var a = Luminance(first); var b = Luminance(second);
        return (Math.Max(a, b) + .05) / (Math.Min(a, b) + .05);
    }

    static ContentPresenter SelectionPresenter(ComboBox combo) => Descendants<ContentPresenter>(combo).Single(presenter => Equals(presenter.Content, combo.SelectionBoxItem));
    static string SelectedText(ComboBox combo) => string.Join("", Descendants<TextBlock>(SelectionPresenter(combo)).Select(text => text.Text));
    static IEnumerable<T> Descendants<T>(DependencyObject root) where T : DependencyObject
    {
        for (var index = 0; index < VisualTreeHelper.GetChildrenCount(root); index++)
        {
            var child = VisualTreeHelper.GetChild(root, index);
            if (child is T match) yield return match;
            foreach (var descendant in Descendants<T>(child)) yield return descendant;
        }
    }
    static void Check(bool condition, string description) { if (!condition) throw new Exception(description); Console.WriteLine("PASS " + description); }
}
