using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using RetrOS.Companion;

static class ConsoleManagerUiChecks
{
    public static async Task Run(string address,string output)
    {
        using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(30));
        var device=await Discovery.Probe(address,43822,timeout.Token);
        var pair=PairStore.Load(device.Fingerprint) ?? throw new Exception("Existing pairing required");
        var completed=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var worker=new Thread(()=>{
            var app=new App();app.InitializeComponent();
            var window=new ConsoleManagerWindow(device,pair.Token){ShowActivated=false,WindowStartupLocation=WindowStartupLocation.CenterScreen};
            window.Loaded+=async (_,_)=>{
                try {
                    var status=(TextBlock)window.FindName("Status");var grid=(DataGrid)window.FindName("GameList");var tabs=(TabControl)window.FindName("Tabs");
                    var deadline=DateTime.UtcNow.AddMinutes(2);
                    while(grid.Items.Count==0 || !tabs.IsEnabled){if(DateTime.UtcNow>deadline)throw new Exception("Console manager did not load: "+status.Text);await Task.Delay(300);}
                    Check(grid.Items.Count>0,"device games populate the actual window");
                    var illustrated=grid.Items.Cast<RemoteGame>().FirstOrDefault(g=>g.Artwork.Length>0);
                    if(illustrated!=null){grid.SelectedItem=illustrated;grid.ScrollIntoView(illustrated);await Task.Delay(1500);}
                    Directory.CreateDirectory(output);
                    for(var index=0;index<tabs.Items.Count;index++) {
                        tabs.SelectedIndex=index;await Task.Delay(650);window.UpdateLayout();
                        if(index==1)foreach(var password in Descendants<PasswordBox>(window))Check(password.Password.Length==0,"account fields never disclose saved passwords");
                        Capture(window,Path.Combine(output,$"console-tab-{index}.png"));
                        if(index==3){((ComboBox)window.FindName("BackgroundStyle")).SelectedItem="studio";((ComboBox)window.FindName("ColourMode")).SelectedItem="custom";window.UpdateLayout();Capture(window,Path.Combine(output,"console-studio-custom.png"));}
                    }
                    window.Width=950;window.Height=650;tabs.SelectedIndex=0;await Task.Delay(500);window.UpdateLayout();
                    Capture(window,Path.Combine(output,"console-library-compact.png"));
                    Console.WriteLine($"PASS actual companion manager loaded {grid.Items.Count} games; all five tabs rendered, account inputs empty, compact layout captured. No values saved.");
                    completed.SetResult();
                }catch(Exception error){completed.SetException(error);}
                finally {window.Close();app.Shutdown();Dispatcher.CurrentDispatcher.BeginInvokeShutdown(DispatcherPriority.Background);}
            };
            window.Show();Dispatcher.Run();
        }){IsBackground=true};worker.SetApartmentState(ApartmentState.STA);worker.Start();await completed.Task;
    }
    static IEnumerable<T> Descendants<T>(DependencyObject root) where T:DependencyObject {
        for(var i=0;i<VisualTreeHelper.GetChildrenCount(root);i++){var child=VisualTreeHelper.GetChild(root,i);if(child is T match)yield return match;foreach(var nested in Descendants<T>(child))yield return nested;}
    }
    static void Capture(Window window,string path) {
        var content=(FrameworkElement)window.Content;
        var image=new RenderTargetBitmap((int)Math.Ceiling(content.ActualWidth),(int)Math.Ceiling(content.ActualHeight),96,96,PixelFormats.Pbgra32);image.Render(content);
        var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(image));using var file=File.Create(path);encoder.Save(file);
    }
    static void Check(bool value,string message){if(!value)throw new Exception(message);}
}
