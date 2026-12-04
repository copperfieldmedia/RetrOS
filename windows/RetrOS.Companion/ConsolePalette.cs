using System.Text.Json;
using System.Windows;
using System.Windows.Media;

namespace RetrOS.Companion;

public sealed record ConsolePalette(IReadOnlyDictionary<string,Color> Colors,int Radius,AmbientSettings? Ambient=null)
{
    public static readonly string[] Roles=["accent","accentText","onAccent","secondaryText","background","panel","raised","line","text","muted","focus"];
    public static ConsolePalette? Parse(JsonElement value)
    {
        try {
            if(value.ValueKind!=JsonValueKind.Object || value.GetProperty("version").GetInt32()!=1)return null;
            var radius=value.GetProperty("radius").GetInt32();if(radius is <0 or >28)return null;
            var colors=new Dictionary<string,Color>();
            foreach(var key in Roles) {
                var hex=value.GetProperty(key).GetString();
                if(hex==null || hex.Length!=7 || hex[0]!='#' || !hex[1..].All(Uri.IsHexDigit))return null;
                colors[key]=(Color)ColorConverter.ConvertFromString(hex);
            }
            // Reject an inaccessible palette as one unit; never mix colors from different phones.
            foreach(var surface in new[]{"background","panel","raised"})
                foreach(var ink in new[]{"text","muted","accentText","secondaryText"})
                    if(Contrast(colors[ink],colors[surface])<4.45)return null;
            if(Contrast(colors["onAccent"],colors["accent"])<4.45 || Contrast(colors["focus"],colors["raised"])<2.95)return null;
            var scene=value.TryGetProperty("ambient",out var ambient)?AmbientSettings.Parse(ambient):null;
            if(scene!=null&&!AmbientReadable(colors,scene))scene=null;
            return new(colors,radius,scene);
        } catch(Exception error) when(error is KeyNotFoundException or InvalidOperationException or FormatException or OverflowException or ArgumentException) {return null;}
    }
    private static bool AmbientReadable(IReadOnlyDictionary<string,Color> colors,AmbientSettings scene)
    {
        static Color Over(Color front,Color back,double alpha)=>Color.FromRgb((byte)Math.Round(front.R*alpha+back.R*(1-alpha)),(byte)Math.Round(front.G*alpha+back.G*(1-alpha)),(byte)Math.Round(front.B*alpha+back.B*(1-alpha)));
        var intensity=scene.Style=="static"?0:scene.Intensity*(scene.Style=="gaming"?.3:1);
        var peak=Over(scene.Accent,Over(scene.Secondary,colors["background"],.22*intensity),.25*intensity);
        if(scene.Style=="gaming")peak=Over(System.Windows.Media.Colors.White,peak,.30*scene.SymbolOpacity*scene.Intensity);
        var panel=Over(scene.PanelBase,peak,scene.PanelOpacity);
        return new[]{peak,panel}.All(surface=>new[]{"text","muted","accentText","secondaryText"}.All(ink=>Contrast(colors[ink],surface)>=4.45));
    }
    public static double Contrast(Color a,Color b)
    {
        static double Channel(byte n){var x=n/255d;return x<=.04045?x/12.92:Math.Pow((x+.055)/1.055,2.4);}
        static double L(Color c)=>.2126*Channel(c.R)+.7152*Channel(c.G)+.0722*Channel(c.B);
        return (Math.Max(L(a),L(b))+.05)/(Math.Min(L(a),L(b))+.05);
    }
    public static void Apply(ResourceDictionary resources,ConsolePalette? palette)
    {
        var defaults=new Dictionary<string,string> {
            ["accent"]="#62E2D0",["accentText"]="#62E2D0",["onAccent"]="#081416",["secondaryText"]="#B69AFF",
            ["background"]="#081416",["panel"]="#102326",["raised"]="#1A3437",["line"]="#35585C",
            ["text"]="#F0F7FF",["muted"]="#A0B6B7",["focus"]="#FFFFFF"
        };
        foreach(var key in Roles) {
            var color=palette?.Colors[key] ?? (Color)ColorConverter.ConvertFromString(defaults[key]);
            var brush=new SolidColorBrush(color);brush.Freeze();
            resources[char.ToUpperInvariant(key[0])+key[1..]]=brush;
        }
        resources["PanelRadius"]=new CornerRadius(palette?.Radius ?? 18);
        var accent = ((SolidColorBrush)resources["Accent"]).Color;
        var line = ((SolidColorBrush)resources["Line"]).Color;
        var raised = ((SolidColorBrush)resources["Raised"]).Color;
        static Color Tint(Color a, Color b, double mix) => Color.FromRgb(
            (byte)Math.Round(a.R+(b.R-a.R)*mix), (byte)Math.Round(a.G+(b.G-a.G)*mix), (byte)Math.Round(a.B+(b.B-a.B)*mix));
        static LinearGradientBrush Gradient(Color start, Color end, double angle) {
            var brush = new LinearGradientBrush(start, end, angle); brush.Freeze(); return brush;
        }
        resources["PanelEdge"] = Gradient(Tint(line,accent,.20), line, 65);
        resources["SelectionFill"] = Gradient(Tint(raised,accent,.075), raised, 12);
        resources["WindowWash"] = Gradient(Color.FromArgb(14,accent.R,accent.G,accent.B), Color.FromArgb(0,accent.R,accent.G,accent.B), 115);
        resources["ControlRadius"]=new CornerRadius(Math.Min(palette?.Radius ?? 10,14));
        var backdrop=new SolidColorBrush(palette?.Ambient?.PanelBase??((SolidColorBrush)resources["Panel"]).Color){Opacity=palette?.Ambient?.PanelOpacity??1};backdrop.Freeze();
        resources["PanelBackdrop"]=backdrop;
    }
}
