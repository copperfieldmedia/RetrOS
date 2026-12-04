using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Xml;
using System.Xml.Linq;

namespace RetrOS.Companion;

public sealed record StudioSettings(bool Enabled,int Density,double SizeMin,double SizeMax,double Opacity,string ColourMode,Color Background,Color[] Palette,double Glow,double Depth,double Vignette,bool Gradient,string Pattern,double Speed,double Tilt,bool FullRotation,double Spin,bool AvoidContent,double ContentFade,double EdgeBias,string Quality,string[] Packs,string MainPack,double MainWeight,long Seed)
{
    public int Count=>!Enabled?0:Math.Min(Density,Quality=="battery"?12:Quality=="balanced"?32:48);
    public int Fps=>Quality=="battery"?15:Quality=="high"?60:30;
    public static StudioSettings Parse(JsonElement j) {
        double N(string key,double min,double max){var v=j.GetProperty(key).GetDouble();if(!double.IsFinite(v)||v<min||v>max)throw new FormatException();return v;}
        string S(string key)=>j.GetProperty(key).GetString()??throw new FormatException();
        string Choice(string key,params string[] allowed){var v=S(key);if(!allowed.Contains(v))throw new FormatException();return v;}
        bool B(string key)=>j.GetProperty(key).GetBoolean();
        Color C(string text){if(text.Length!=7||text[0]!='#'||!text[1..].All(Uri.IsHexDigit))throw new FormatException();return (Color)ColorConverter.ConvertFromString(text);}
        var packs=j.GetProperty("selectedPacks").EnumerateArray().Select(x=>x.GetString()??"").Distinct().ToArray();if(packs.Length>62||packs.Any(x=>!StudioBackdrop.All.Any(i=>i.Pack==x)))throw new FormatException();
        var palette=j.GetProperty("palette").EnumerateArray().Select(x=>C(x.GetString()??"")).ToArray();if(palette.Length!=3)throw new FormatException();
        var min=N("sizeMin",16,220);var max=N("sizeMax",16,220);if(min>max)throw new FormatException();
        return new(B("enabled"),(int)N("density",0,64),min,max,N("opacity",0,1),Choice("colourMode","theme","classic","custom","cycle"),C(S("backgroundColor")),palette,N("glow",0,35),N("depth",0,1),N("vignette",0,1),B("gradientEnabled"),Choice("pattern","drift","diagonal","rise","orbit","bounce","static"),N("speed",0,3),N("tilt",0,45),B("fullRotation"),N("spinSpeed",0,30),B("avoidContent"),N("contentFade",0,1),N("edgeBias",0,1),Choice("quality","battery","balanced","high"),packs,S("mainPack"),N("mainWeight",1,10),(long)N("seed",0,4294967295));
    }
}

internal sealed class StudioBackdrop
{
    internal sealed record Icon(string Id,string Pack,string Category,string Asset);
    private static Stream Resource(string name)=>typeof(StudioBackdrop).Assembly.GetManifestResourceStream("background-studio/"+name)??throw new InvalidOperationException("Missing studio asset");
    private static readonly Lazy<Icon[]> icons=new(()=>{using var j=JsonDocument.Parse(Resource("manifest.json"));return j.RootElement.GetProperty("icons").EnumerateArray().Select(i=>new Icon(i.GetProperty("id").GetString()!,i.GetProperty("pack").GetString()!,i.GetProperty("category").GetString()!,i.GetProperty("asset").GetString()!)).ToArray();});
    internal static Icon[] All=>icons.Value;
    private Icon[] instances=[];
    private Dictionary<string,ImageBrush> masks=[];
    private string cacheKey="";
    public void Prepare(StudioSettings s) {
        var key=string.Join('|',s.Packs.Order())+$"/{s.MainPack}/{s.MainWeight}/{s.Seed}/{s.Count}/{s.Glow}/{s.Quality}";if(key==cacheKey)return;
        var pool=All.Where(i=>s.Packs.Contains(i.Pack)).SelectMany(i=>Enumerable.Repeat(i,i.Pack==s.MainPack?(int)Math.Round(s.MainWeight):1)).ToArray();
        instances=pool.Length==0?[]:Enumerable.Range(0,s.Count).Select(i=>pool[Math.Min(pool.Length-1,(int)(F((i+1)*.61803398875+s.Seed*.000013)*pool.Length))]).ToArray();
        var next=new Dictionary<string,ImageBrush>();var pixels=s.Quality=="battery"?128:256;var glow=Math.Round(s.Glow/35*8);
        foreach(var icon in instances.DistinctBy(i=>i.Id)) {
            using var stream=Resource(icon.Asset);using var reader=XmlReader.Create(stream,new XmlReaderSettings{DtdProcessing=DtdProcessing.Prohibit,XmlResolver=null});var svg=XDocument.Load(reader);
            var view=svg.Root!.Attribute("viewBox")!.Value.Split(new[]{' ',','},StringSplitOptions.RemoveEmptyEntries).Select(x=>double.Parse(x,System.Globalization.CultureInfo.InvariantCulture)).ToArray();
            var outline=new GeometryGroup();foreach(var path in svg.Descendants().Where(x=>x.Name.LocalName=="path")) {
                var geometry=Geometry.Parse(path.Attribute("d")!.Value).Clone();
                if(path.Attribute("transform") is {} transform) {
                    var match=System.Text.RegularExpressions.Regex.Match(transform.Value.Trim(),@"^matrix\(([^)]+)\)$");
                    var values=match.Success?match.Groups[1].Value.Split(new[]{' ',','},StringSplitOptions.RemoveEmptyEntries).Select(x=>double.Parse(x,System.Globalization.CultureInfo.InvariantCulture)).ToArray():[];
                    if(values.Length!=6||values.Any(x=>!double.IsFinite(x)))throw new FormatException("Unsupported bundled SVG transform");
                    geometry.Transform=new MatrixTransform(new Matrix(values[0],values[1],values[2],values[3],values[4],values[5]));
                }
                outline.Children.Add(geometry);
            }outline.Freeze();
            var visual=new DrawingVisual();using(var dc=visual.RenderOpen()) {
                var scale=pixels/Math.Max(view[2],view[3]);dc.PushTransform(new TranslateTransform((pixels-view[2]*scale)/2,(pixels-view[3]*scale)/2));dc.PushTransform(new ScaleTransform(scale,scale));dc.PushTransform(new TranslateTransform(-view[0],-view[1]));
                void Stroke(double width,double alpha){var pen=new Pen(Brush(Colors.White,alpha),width){StartLineCap=PenLineCap.Round,EndLineCap=PenLineCap.Round,LineJoin=PenLineJoin.Round};pen.Freeze();dc.DrawGeometry(null,pen,outline);}
                if(glow>0){Stroke(4.08+glow*1.6,.08);Stroke(4.08+glow*.7,.2);}Stroke(4.08,1);dc.Pop();dc.Pop();dc.Pop();
            }
            var bitmap=new RenderTargetBitmap(pixels,pixels,96,96,PixelFormats.Pbgra32);bitmap.Render(visual);bitmap.Freeze();var mask=new ImageBrush(bitmap){Stretch=Stretch.Fill};mask.Freeze();next[icon.Id]=mask;
        }
        masks=next;cacheKey=key;
    }
    private static double F(double n)=>n-Math.Floor(n);
    private static double Reflect(double n){var p=(n%2+2)%2;return p<=1?p:2-p;}
    private readonly Dictionary<Color,SolidColorBrush> brushes=[];
    private SolidColorBrush Brush(Color c,double alpha=1){if(alpha!=1)c=Color.FromArgb((byte)Math.Round(c.A*alpha),c.R,c.G,c.B);if(brushes.TryGetValue(c,out var existing))return existing;if(brushes.Count>=1024)brushes.Clear();var b=new SolidColorBrush(c);b.Freeze();brushes[c]=b;return b;}
    private static Color Mix(Color a,Color b,double t)=>Color.FromRgb((byte)(a.R+(b.R-a.R)*t),(byte)(a.G+(b.G-a.G)*t),(byte)(a.B+(b.B-a.B)*t));
    private static Color Cycle(double degrees) {
        var h=Math.Floor(degrees%360)/60;const double chroma=.512;var x=chroma*(1-Math.Abs(h%2-1));const double m=.424;
        var (r,g,b)=h switch {<1=>(chroma,x,0d),<2=>(x,chroma,0d),<3=>(0d,chroma,x),<4=>(0d,x,chroma),<5=>(x,0d,chroma),_=>(chroma,0d,x)};
        return Color.FromRgb((byte)Math.Round((r+m)*255),(byte)Math.Round((g+m)*255),(byte)Math.Round((b+m)*255));
    }
    public void Draw(DrawingContext dc,AmbientSettings ambient,double seconds,double w,double h) {
        var s=ambient.Studio;if(s==null)return;
        dc.DrawRectangle(Brush(s.Background),null,new Rect(0,0,w,h));
        if(s.Gradient)dc.DrawRectangle(new RadialGradientBrush(ambient.Accent,Colors.Transparent){Opacity=.12,Center=new Point(.7,.2),GradientOrigin=new Point(.7,.2),RadiusX=.8,RadiusY=.8},null,new Rect(0,0,w,h));
        var time=s.Pattern=="static"?0:seconds*s.Speed;
        for(var i=0;i<instances.Length;i++) {
            var icon=instances[i];var seed=s.Seed*.000013;var a=F(i*.61803398875+seed);var b=F(i*.41421356237+seed*.7);var layer=.65+.35*F(i*1.73);
            var extent=(s.SizeMin+(s.SizeMax-s.SizeMin)*a)*Math.Max(.5,Math.Min(w,h)/800)*(1-s.Depth*(1-layer));var travel=time*.018*layer;
            var (x,y)=s.Pattern switch {"diagonal"=>(F(a+travel),F(b+travel*.7)),"rise"=>(a,F(b-travel)),"orbit"=>(.5+Math.Cos(time*.08+i)*(.15+.32*a),.5+Math.Sin(time*.08+i)*(.15+.32*b)),"bounce"=>(Reflect(a+travel),Reflect(b+travel*.7)),"static"=>(a,b),_=>(.5-.5*Math.Cos((a+travel)*2*Math.PI),.5-.5*Math.Cos((b+travel*.7)*2*Math.PI))};
            x+=(x<.5?-1:1)*s.EdgeBias*.15*(1-Math.Abs(x-.5)*2);var margin=extent*.72;var central=Math.Clamp(1-Math.Abs(x-.5)*2,0,1)*Math.Clamp(1-Math.Abs(y-.5)*2,0,1);
            var alpha=s.Opacity*(1-s.Depth*(1-layer))*(s.AvoidContent?1-s.ContentFade*central:1);
            var color=s.ColourMode switch {"custom"=>s.Palette[i%3],"cycle"=>Cycle(time*8+i*37),"classic"=>icon.Pack.Contains("Nintendo")||icon.Category=="Nintendo Series"?Color.FromRgb(255,114,122):icon.Pack.Contains("Sega")||icon.Pack=="Sonic"?Color.FromRgb(92,185,255):icon.Pack.Contains("PlayStation")?Color.FromRgb(170,179,255):icon.Pack.Contains("Xbox")?Color.FromRgb(119,220,134):s.Palette[i%3],_=>Mix(ambient.Accent,ambient.Secondary,a)};
            var angle=s.FullRotation?time*s.Spin*(i%2==0?1:-1):Math.Sin(time*.3+i)*s.Tilt;
            dc.PushTransform(new TranslateTransform(margin+Math.Max(0,w-margin*2)*x,margin+Math.Max(0,h-margin*2)*y));dc.PushTransform(new RotateTransform(angle));dc.PushOpacity(alpha);dc.PushOpacityMask(masks[icon.Id]);dc.DrawRectangle(Brush(color),null,new Rect(-extent/2,-extent/2,extent,extent));dc.Pop();dc.Pop();dc.Pop();dc.Pop();
        }
        if(s.Vignette>0)dc.DrawRectangle(new RadialGradientBrush(Colors.Transparent,Colors.Black){Opacity=s.Vignette*.75,RadiusX=.7,RadiusY=.7},null,new Rect(0,0,w,h));
    }
}
