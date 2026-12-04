using System.Text.Json;
using System.Windows.Media;

namespace RetrOS.Companion;

public sealed record AmbientSettings(string Style,Color Accent,Color Secondary,double Intensity,double Speed,bool ReducedMotion,bool LowPower,double PanelOpacity,Color PanelBase,
    string SymbolSet,string SymbolMotion,string SymbolColors,Color SymbolColor,Color SymbolSecondary,int SymbolCount,double SymbolSize,double SymbolGlow,double SymbolOpacity,double SymbolRotation,StudioSettings? Studio=null)
{
    public static AmbientSettings? Parse(JsonElement value)
    {
        try {
            if(value.GetProperty("version").GetInt32()!=1)return null;
            string Choice(string key,params string[] choices){var s=value.GetProperty(key).GetString()!;if(!choices.Contains(s))throw new FormatException();return s;}
            double Number(string key,double min=0,double max=1){var n=value.GetProperty(key).GetDouble();if(!double.IsFinite(n)||n<min||n>max)throw new FormatException();return n;}
            Color ColorValue(string key){var s=value.GetProperty(key).GetString();if(s==null||s.Length!=7||s[0]!='#'||!s[1..].All(Uri.IsHexDigit))throw new FormatException();return (Color)ColorConverter.ConvertFromString(s);}
            var count=value.GetProperty("symbolCount").GetInt32();if(count is <4 or >28)return null;
            return new(Choice("style","studio","gaming","aurora","nebula","prism","stars","static"),ColorValue("accent"),ColorValue("secondary"),Number("intensity"),Number("speed"),value.GetProperty("reducedMotion").GetBoolean(),value.GetProperty("lowPower").GetBoolean(),Number("panelOpacity",.5),ColorValue("panelBase"),
                Choice("symbolSet","mixed","consoles","games"),Choice("symbolMotion","float","bounce"),Choice("symbolColors","theme","custom","cycle"),ColorValue("symbolColor"),ColorValue("symbolSecondary"),count,Number("symbolSize"),Number("symbolGlow"),Number("symbolOpacity"),Number("symbolRotation"),value.TryGetProperty("studio",out var studio)?StudioSettings.Parse(studio):null);
        } catch(Exception error) when(error is KeyNotFoundException or InvalidOperationException or FormatException or OverflowException or ArgumentException){return null;}
    }
}
