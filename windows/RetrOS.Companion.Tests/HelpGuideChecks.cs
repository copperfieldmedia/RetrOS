using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using RetrOS.Companion;

internal static class HelpGuideChecks
{
    public static void Run()
    {
        var guide = HelpGuide.Current;
        if (guide.Topics.Select(t => t.Id).Distinct().Count() != guide.Topics.Length ||
            guide.Setup.Concat(guide.Topics.SelectMany(t => t.Related)).Any(id => guide.Topic(id) == null))
            throw new InvalidDataException("Invalid help index or related guide.");
        if (!guide.Search("developer password").Any(t => t.Id == "screenscraper") ||
            guide.Topics.SelectMany(t => t.Links).Any(l => new Uri(l.Url).Scheme != "https"))
            throw new InvalidDataException("Account instructions or official links missing.");

        var tools = new List<string>();
        var window = new HelpWindow(true, 0, tools.Add, persist:false);
        T Element<T>(string name) where T : FrameworkElement => (T)window.FindName(name);
        void Click(string name) => Element<Button>(name).RaiseEvent(new RoutedEventArgs(Button.ClickEvent));
        Click("Next"); Click("Next");
        if (!Element<TextBlock>("ArticleTitle").Text.Contains("Pair")) throw new Exception("Incorrect setup step.");
        Capture(window, "companion-setup", 902, 630);
        Element<TextBox>("SearchBox").Text = "developer password";
        Element<ListBox>("Index").SelectedItem = guide.Topic("screenscraper");
        if (Element<TextBlock>("ArticleTitle").Text != guide.Topic("screenscraper").Title) throw new Exception("Search did not open the article.");
        Capture(window, "companion-help", 902, 630);
        Click("Back");
        if (!Element<TextBlock>("ArticleTitle").Text.Contains("Pair") || Element<TextBox>("SearchBox").Text != "" ||
            Element<ListBox>("Index").Items.Count != guide.Setup.Length)
            throw new Exception("Returning from search did not restore the complete setup index and current step.");
        Capture(window, "companion-help-small", 616, 452);
        window.Close();
        window = new HelpWindow(false, 2, tools.Add, persist:false);
        if (!Equals(Element<Button>("Replay").Content, "Resume setup")) throw new Exception("Missing setup resume action.");
        Click("Replay");
        if (Element<TextBlock>("ArticleTitle").Text != guide.Topic(guide.Setup[2]).Title)
            throw new Exception("Reopening Help lost the saved setup step.");
        window.Close();
        Console.WriteLine("PASS help search, official account links, related articles and return to setup");
    }
    private static void Capture(Window window, string name, int width, int height)
    {
        var content = (FrameworkElement)window.Content;
        content.Measure(new Size(width,height)); content.Arrange(new Rect(0,0,width,height)); content.UpdateLayout();
        var next = (Button)window.FindName("Next");
        if (next.IsVisible && next.TranslatePoint(new Point(next.ActualWidth,next.ActualHeight),content).Y > height+.5)
            throw new Exception("Setup controls are clipped.");
        var output=Environment.GetEnvironmentVariable("RETROS_UI_SNAPSHOT_DIR");
        if (string.IsNullOrEmpty(output)) return;
        Directory.CreateDirectory(output);
        var image=new RenderTargetBitmap(width,height,96,96,PixelFormats.Pbgra32);
        var background=new DrawingVisual(); using(var dc=background.RenderOpen()) dc.DrawRectangle(window.Background,null,new Rect(0,0,width,height));
        image.Render(background); image.Render(content); var png=new PngBitmapEncoder(); png.Frames.Add(BitmapFrame.Create(image));
        using var target=File.Create(Path.Combine(output,name+".png")); png.Save(target);
    }
}
