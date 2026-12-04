using System.Diagnostics;
using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using System.Xml;
using System.Xml.Linq;

namespace RetrOS.Companion;

public sealed class AmbientBackdrop : FrameworkElement
{
    private sealed record Symbol(string Category,Geometry[] Paths);
    private static readonly Lazy<Symbol[]> symbols=new(LoadSymbols);
    private static readonly Lazy<Dictionary<string,Symbol[]>> symbolSets=new(()=>new Dictionary<string,Symbol[]> {
        ["mixed"]=symbols.Value,["consoles"]=symbols.Value.Where(s=>s.Category=="consoles").ToArray(),["games"]=symbols.Value.Where(s=>s.Category=="games").ToArray()
    });
    private readonly DispatcherTimer timer=new(){Interval=TimeSpan.FromMilliseconds(34)};
    private readonly Stopwatch clock=new();
    private Window? owner;
    private ConsolePalette? palette;
    private double seconds;
    private readonly StudioBackdrop studio=new();
    private double cachedGlow=-1;
    private Dictionary<Symbol,ImageBrush> masks=[];
    public AmbientSettings? Settings=>palette?.Ambient;
    public bool AnimationRunning=>timer.IsEnabled;
    public AmbientBackdrop()
    {
        IsHitTestVisible=false;Focusable=false;ClipToBounds=true;
        timer.Tick+=(_,_)=>{seconds+=Math.Min(clock.Elapsed.TotalSeconds,.1)*(Settings?.Style=="studio"?1:(.15+.85*(Settings?.Speed??0)));clock.Restart();InvalidateVisual();};
        Loaded+=(_,_)=>{owner=Window.GetWindow(this);if(owner!=null)owner.StateChanged+=VisibilityChanged;SystemParameters.StaticPropertyChanged+=SystemChanged;UpdateClock();};
        Unloaded+=(_,_)=>{timer.Stop();clock.Reset();if(owner!=null)owner.StateChanged-=VisibilityChanged;SystemParameters.StaticPropertyChanged-=SystemChanged;owner=null;};
        IsVisibleChanged+=(_,_)=>UpdateClock();
    }
    private void VisibilityChanged(object? sender,EventArgs e)=>UpdateClock();
    private void SystemChanged(object? sender,System.ComponentModel.PropertyChangedEventArgs e){if(e.PropertyName==nameof(SystemParameters.ClientAreaAnimation))UpdateClock();}
    public void SetPalette(ConsolePalette? value){palette=value;if(Settings is {Style:"studio",Studio:not null} s)studio.Prepare(s.Studio);PrepareMasks();UpdateClock();InvalidateVisual();}
    private void PrepareMasks()
    {
        if(Settings is not {Style:"gaming"} settings)return;
        var glow=Math.Round(settings.SymbolGlow*32)/32;
        if(glow==cachedGlow&&masks.Count>0)return;
        var next=new Dictionary<Symbol,ImageBrush>();
        foreach(var symbol in symbols.Value) {
            var visual=new DrawingVisual();
            using(var dc=visual.RenderOpen()) {
                dc.PushTransform(new ScaleTransform(512d/132,512d/132));
                dc.PushTransform(new TranslateTransform(16,16));
                void Stroke(double width,double alpha){var pen=new Pen(Brush(Colors.White,alpha),width){StartLineCap=PenLineCap.Round,EndLineCap=PenLineCap.Round,LineJoin=PenLineJoin.Round};pen.Freeze();foreach(var path in symbol.Paths)dc.DrawGeometry(null,pen,path);}
                if(glow>0){Stroke(12*glow+3,.10*glow);Stroke(6*glow+2.4,.22*glow);}Stroke(2.4,1);
                dc.Pop();dc.Pop();
            }
            var bitmap=new RenderTargetBitmap(512,512,96,96,PixelFormats.Pbgra32);bitmap.Render(visual);bitmap.Freeze();
            var mask=new ImageBrush(bitmap){Stretch=Stretch.Fill};mask.Freeze();next[symbol]=mask;
        }
        masks=next;cachedGlow=glow;
    }
    private void UpdateClock()
    {
        var s=Settings;
        var moving=IsLoaded&&IsVisible&&owner?.WindowState!=WindowState.Minimized&&s!=null&&s.Style!="static"&&!s.ReducedMotion&&!s.LowPower&&(s.Style=="studio"?s.Studio is {Enabled:true,Speed:>0,Pattern:not "static"}:s.Speed>0)&&SystemParameters.ClientAreaAnimation;
        timer.Interval=TimeSpan.FromMilliseconds(1000d/(s?.Style=="studio"?s.Studio?.Fps??30:30));
        if(moving&&!timer.IsEnabled){clock.Restart();timer.Start();}
        else if(!moving){timer.Stop();clock.Reset();}
    }
    private static Symbol[] LoadSymbols()
    {
        Stream Resource(string name)=>typeof(AmbientBackdrop).Assembly.GetManifestResourceStream("gaming-background/"+name)??throw new InvalidOperationException("Missing bundled symbol");
        using var catalog=JsonDocument.Parse(Resource("catalog.json"));
        return catalog.RootElement.EnumerateArray().Select(item=>{
            using var stream=Resource(item.GetProperty("id").GetString()+".svg");
            using var reader=XmlReader.Create(stream,new XmlReaderSettings{DtdProcessing=DtdProcessing.Prohibit,XmlResolver=null});
            var svg=XDocument.Load(reader);
            var outline=new GeometryGroup();
            foreach(var element in svg.Descendants().Where(e=>e.Name.LocalName=="path"))outline.Children.Add(Geometry.Parse(element.Attribute("d")!.Value));
            outline.Freeze();
            Geometry[] paths=[outline];
            return new Symbol(item.GetProperty("category").GetString()!,paths);
        }).ToArray();
    }
    public static int BundledSymbolCount=>symbols.Value.Length;
    public static double Fraction(double n)=>n-Math.Floor(n);
    public static double Reflect(double n){var p=((n%2)+2)%2;return p<=1?p:2-p;}
    private static SolidColorBrush Brush(Color color,double alpha=1){var b=new SolidColorBrush(color){Opacity=alpha};b.Freeze();return b;}
    private static Color Mix(Color a,Color b,double t)=>Color.FromRgb((byte)Math.Round(a.R+(b.R-a.R)*t),(byte)Math.Round(a.G+(b.G-a.G)*t),(byte)Math.Round(a.B+(b.B-a.B)*t));
    private static Color Cycle(double degrees)
    {
        var h=degrees/60;var c=.8*(1-Math.Abs(2*.68-1));var x=c*(1-Math.Abs(h%2-1));var m=.68-c/2;
        var rgb=h switch {<1=>(c,x,0d),<2=>(x,c,0d),<3=>(0d,c,x),<4=>(0d,x,c),<5=>(x,0d,c),_=>(c,0d,x)};
        return Color.FromRgb((byte)Math.Round((rgb.Item1+m)*255),(byte)Math.Round((rgb.Item2+m)*255),(byte)Math.Round((rgb.Item3+m)*255));
    }
    protected override void OnRender(DrawingContext dc)
    {
        base.OnRender(dc);var s=Settings;if(s==null||s.Style=="static"||ActualWidth<=0||ActualHeight<=0)return;
        var w=ActualWidth;var h=ActualHeight;if(s.Style=="studio"){studio.Draw(dc,s,seconds,w,h);return;}var phase=seconds*.12;var intensity=s.Intensity*(s.Style=="gaming"?.3:1);
        void Glow(Color color,double opacity,double x,double y,double radius){var brush=new RadialGradientBrush(color,Colors.Transparent){Opacity=opacity};dc.DrawEllipse(brush,null,new Point(x,y),radius,radius);}
        Glow(s.Secondary,.22*intensity,w*(.72+.1*Math.Sin(phase)),h*.15,w*.6);
        Glow(s.Accent,.25*intensity,w*.2,h*.7,w*.65);
        if(s.Style=="gaming") {DrawSymbols(dc,s,w,h);return;}
        if(s.Style is "stars" or "nebula") {
            for(var i=0;i<=65;i++)dc.DrawEllipse(Brush(palette!.Colors["text"],(.12+i%4*.06)*intensity),null,new Point((i*173.31+phase*9)%w,(i*i*37.73)%h),i%5==0?1.7:.8,i%5==0?1.7:.8);
        } else if(s.Style=="prism") {
            for(var i=0;i<=5;i++)dc.DrawLine(new Pen(Brush(i%2==0?s.Accent:s.Secondary,(i%2==0?.09:.12)*intensity),35),new Point(w*i*.25+Math.Sin(phase)*40,-100),new Point(w*i*.25-h,h+100));
        } else for(var i=0;i<=4;i++) {
            var path=new StreamGeometry();using(var context=path.Open()){context.BeginFigure(new Point(w*.3,-100),false,false);context.BezierTo(new Point(w*(.3+i*.12),h*.2),new Point(w*(.8+Math.Sin(phase+i)*.1),h*.5),new Point(w*(1.1+i*.05),h),true,false);}
            dc.DrawGeometry(null,new Pen(Brush(s.Accent,.028*intensity),50+i*20),path);
        }
    }
    private void DrawSymbols(DrawingContext dc,AmbientSettings s,double w,double h)
    {
        var set=symbolSets.Value.GetValueOrDefault(s.SymbolSet,symbols.Value);
        if(set.Length==0||s.SymbolOpacity==0||s.Intensity==0)return;
        dc.PushOpacity(.30*s.SymbolOpacity*s.Intensity);
        for(var i=0;i<s.SymbolCount;i++) {
            var size=Math.Min(w,h)*(.08+.16*s.SymbolSize)*(.8+.4*Fraction(i*1.73));var margin=size*.82;
            var sx=Fraction(i*.61803398875+.11);var sy=Fraction(i*.41421356237+.29);
            var tx=seconds*.045*(.7+Fraction(i*.371));var ty=seconds*.045*(.6+Fraction(i*.527));
            var x=s.SymbolMotion=="float"?.5-.5*Math.Cos((sx+tx)*2*Math.PI):Reflect(sx+tx);
            var y=s.SymbolMotion=="float"?.5-.5*Math.Cos((sy+ty)*2*Math.PI):Reflect(sy+ty);
            var color=s.SymbolColors=="cycle"?Cycle((seconds*8+i*37)%360):Mix(s.SymbolColors=="custom"?s.SymbolColor:s.Accent,s.SymbolColors=="custom"?s.SymbolSecondary:s.Secondary,Fraction(i*.381966));
            dc.PushTransform(new TranslateTransform(margin+Math.Max(0,w-2*margin)*x,margin+Math.Max(0,h-2*margin)*y));
            dc.PushTransform(new RotateTransform(Math.Sin(seconds*.15+i*1.7)*30*s.SymbolRotation));
            dc.PushTransform(new ScaleTransform(size/100,size/100));dc.PushTransform(new TranslateTransform(-50,-50));
            if(masks.TryGetValue(set[i%set.Length],out var mask)) {
                dc.PushOpacityMask(mask);dc.DrawRectangle(Brush(color),null,new Rect(-16,-16,132,132));dc.Pop();
            }
            dc.Pop();dc.Pop();dc.Pop();dc.Pop();
        }
        dc.Pop();
    }
}
