using System.IO;
using System.Reflection;
using System.Security.Cryptography;
using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using RetrOS.Companion;

static class AmbientChecks
{
    public static Dictionary<string,object> Settings()=>new() {
        ["version"]=1,["style"]="gaming",["accent"]="#FFBF86",["secondary"]="#FF8FAB",["intensity"]=1d,["speed"]=.35,["reducedMotion"]=false,["lowPower"]=false,["panelOpacity"]=.7,["panelBase"]="#382418",
        ["symbolSet"]="mixed",["symbolMotion"]="bounce",["symbolColors"]="theme",["symbolColor"]="#00FF00",["symbolSecondary"]="#FF00FF",["symbolCount"]=14,["symbolSize"]=.5,["symbolGlow"]=.8,["symbolOpacity"]=1d,["symbolRotation"]=.35
    };
    public static void Run(MainWindow window)
    {
        var settings=Settings();var data=ConsolePaletteChecks.Ember();data["ambient"]=settings;
        var inconsistent=new Dictionary<string,object>(data){["ambient"]=new Dictionary<string,object>(settings){["accent"]="#FFFFFF",["secondary"]="#FFFFFF",["symbolColors"]="custom",["symbolColor"]="#FFFFFF",["symbolSecondary"]="#FFFFFF"}};
        Check(ConsolePaletteChecks.Parse(inconsistent).Ambient==null,"inconsistent bright scene falls back to opaque panels without losing the valid palette");
        var staticPanel=new Dictionary<string,object>(data){["ambient"]=new Dictionary<string,object>(settings){["style"]="static",["panelBase"]="#FFFFFF",["panelOpacity"]=1d}};
        Check(ConsolePaletteChecks.Parse(staticPanel).Ambient==null,"static scene cannot inject unreadable white cards into a dark palette");
        foreach(var ink in new[]{"text","muted","accentText","secondaryText"})data[ink]="#FFFFFF";
        var palette=ConsolePaletteChecks.Parse(data);
        Check(palette.Ambient is {Style:"gaming",SymbolCount:14},"Android background fields parse without library/account data");
        Check(AmbientBackdrop.BundledSymbolCount==12,"all shared SVGs parse into Windows geometry");
        foreach(var pair in new Dictionary<string,object>{["style"]="remote-url",["symbolCount"]=1000,["symbolColor"]="file:///private",["speed"]=-1,["symbolSize"]=double.PositiveInfinity}) {
            var bad=new Dictionary<string,object>(settings){[pair.Key]=pair.Value};
            if(pair.Value is double v && double.IsInfinity(v))continue; // JSON itself rejects non-finite numeric values.
            Check(AmbientSettings.Parse(JsonSerializer.SerializeToElement(bad))==null,"malformed ambient data uses a still fallback");
        }
        Check(ConsolePaletteChecks.Parse(ConsolePaletteChecks.Ember()).Ambient==null,"older phones retain their palette without animation settings");
        var backdrop=new AmbientBackdrop();backdrop.SetPalette(palette);
        Check(!backdrop.IsHitTestVisible&&!backdrop.Focusable&&!backdrop.AnimationRunning,"decorative background cannot intercept clicks or animate while unloaded");
        var first=Render(backdrop);
        var custom=palette with {Ambient=palette.Ambient! with {SymbolColors="custom",SymbolSet="games"}};
        backdrop.SetPalette(custom);Check(!first.SequenceEqual(Render(backdrop)),"custom symbol colours and selected set change the rendered scene");
        backdrop.SetPalette(palette with {Ambient=palette.Ambient! with {Style="static"}});Check(Render(backdrop).All(b=>b==0),"static background renders no moving decoration");
        typeof(MainWindow).GetMethod("ApplyTheme",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[palette]);
        var scene=(AmbientBackdrop)window.FindName("AmbientScene");
        Check(scene.Settings==palette.Ambient&&window.Model.ThemeStatus=="Console theme & background synced","connected window applies the exact background settings with the palette");
        Check(((SolidColorBrush)window.Resources["PanelBackdrop"]).Opacity==.7,"glass panels inherit the phone opacity");
        var path=Path.GetFullPath("artifacts/screenshots/companion-gaming-fixture.png");Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var content=(FrameworkElement)window.Content;content.Measure(new Size(1324,821));content.Arrange(new Rect(0,0,1324,821));content.UpdateLayout();
        var bitmap=new RenderTargetBitmap(1324,821,96,96,PixelFormats.Pbgra32);
        var background=new DrawingVisual();using(var drawing=background.RenderOpen())drawing.DrawRectangle(window.Background,null,new Rect(0,0,1324,821));bitmap.Render(background);bitmap.Render(content);
        var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(bitmap));using(var output=File.Create(path))encoder.Save(output);
        typeof(MainWindow).GetMethod("ApplyTheme",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[null]);
        Check(scene.Settings==null&&!scene.AnimationRunning,"switching away from console clears its decorative settings");
        using var studioResource=typeof(AmbientBackdrop).Assembly.GetManifestResourceStream("background-studio/presets.json")!;
        using var studioDocument=JsonDocument.Parse(studioResource);
        var studioSettings=new Dictionary<string,object>(settings){["style"]="studio",["studio"]=studioDocument.RootElement.GetProperty("defaults").Clone()};
        data["ambient"]=studioSettings;
        var studioPalette=ConsolePaletteChecks.Parse(data);
        Check(studioPalette.Ambient?.Studio is {Count:24,Fps:30},"phone studio payload preserves packs, count and frame budget");
        backdrop.SetPalette(studioPalette);var studioPixels=Render(backdrop);
        Check(studioPixels.Any(b=>b!=0)&&!studioPixels.SequenceEqual(first),"shared studio SVG packs render as a distinct scene");
        var studioSpec=studioPalette.Ambient!.Studio!;
        var studioType=typeof(AmbientBackdrop).Assembly.GetType("RetrOS.Companion.StudioBackdrop")!;
        var outlineRenderer=Activator.CreateInstance(studioType,true)!;
        studioType.GetMethod("Prepare")!.Invoke(outlineRenderer,[studioSpec with {Packs=["Nintendo Hardware"],MainPack="Nintendo Hardware",Density=48,Quality="high",Glow=0}]);
        var masks=(Dictionary<string,ImageBrush>)studioType.GetField("masks",BindingFlags.Instance|BindingFlags.NonPublic)!.GetValue(outlineRenderer)!;
        var n64=(BitmapSource)masks["platforms/nintendo-hardware/n64-n-emblem"].ImageSource;
        var outlinePixels=new byte[n64.PixelWidth*n64.PixelHeight*4];n64.CopyPixels(outlinePixels,n64.PixelWidth*4,0);
        for(var left=0;left<256;left+=128)for(var top=0;top<256;top+=128) {
            var visible=0;for(var y=top;y<top+128;y++)for(var x=left;x<left+128;x++)if(outlinePixels[(y*256+x)*4+3]>0)visible++;
            Check(visible>400,$"N64 transformed outline renders in quadrant {left},{top}");
        }
        backdrop.SetPalette(studioPalette with {Ambient=studioPalette.Ambient with {Studio=studioSpec with {Packs=["Sonic"],MainPack="Sonic",Glow=24,ColourMode="cycle"}}});
        Check(!studioPixels.SequenceEqual(Render(backdrop)),"changing studio pack, glow and colour updates the cached scene");
        Check((studioSpec with {Density=64,Quality="battery"}).Count==12&&(studioSpec with {Quality="battery"}).Fps==15,"studio battery preset caps work on Windows too");
        typeof(MainWindow).GetMethod("ApplyTheme",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[studioPalette]);
        content.Measure(new Size(1324,821));content.Arrange(new Rect(0,0,1324,821));content.UpdateLayout();
        var studioBitmap=new RenderTargetBitmap(1324,821,96,96,PixelFormats.Pbgra32);studioBitmap.Render(background);studioBitmap.Render(content);
        var studioEncoder=new PngBitmapEncoder();studioEncoder.Frames.Add(BitmapFrame.Create(studioBitmap));using(var output=File.Create(Path.GetFullPath("artifacts/screenshots/companion-studio-fixture.png")))studioEncoder.Save(output);
        typeof(MainWindow).GetMethod("ApplyTheme",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[null]);
    }
    static byte[] Render(AmbientBackdrop view){view.Measure(new Size(900,600));view.Arrange(new Rect(0,0,900,600));view.UpdateLayout();var image=new RenderTargetBitmap(900,600,96,96,PixelFormats.Pbgra32);image.Render(view);var bytes=new byte[900*600*4];image.CopyPixels(bytes,900*4,0);return bytes;}
    static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
