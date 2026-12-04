using System.Text.Json;
using System.Windows;
using System.Windows.Media;
using RetrOS.Companion;

static class ConsolePaletteChecks
{
    public static Dictionary<string,object> Ember()=>new() {
        ["version"]=1,["radius"]=24,["accent"]="#FFBF86",["accentText"]="#FFBF86",["onAccent"]="#180C06",
        ["secondaryText"]="#FFB3CC",["background"]="#180C06",["panel"]="#382418",["raised"]="#4D3022",
        ["line"]="#9C7D68",["text"]="#FFF1E8",["muted"]="#E0CAB8",["focus"]="#FFBF86"
    };
    public static ConsolePalette Parse(Dictionary<string,object> data)=>ConsolePalette.Parse(JsonSerializer.SerializeToElement(data)) ?? throw new Exception("Expected valid palette");
    public static void Run(MainWindow window)
    {
        var data=Ember();var valid=Parse(data);
        foreach(var key in ConsolePalette.Roles)Check(valid.Colors.ContainsKey(key),"theme role "+key+" is complete");
        foreach(var invalid in new Dictionary<string,object>[] {new(data){["version"]=2},new(data){["radius"]=999},new(data){["panel"]="https://example.invalid/image"},new(data){["onAccent"]="#FFBF86"},new(data){["text"]="#000000"}})
            Check(ConsolePalette.Parse(JsonSerializer.SerializeToElement(invalid))==null,"unsupported, unbounded or unreadable theme falls back as a unit");
        var missing=new Dictionary<string,object>(data);missing.Remove("focus");
        Check(ConsolePalette.Parse(JsonSerializer.SerializeToElement(missing))==null,"partial palette is never mixed into current colors");
        using var json=JsonDocument.Parse("null");Check(ConsolePalette.Parse(json.RootElement)==null,"older receiver without palette remains compatible");
        var other=new MainWindow();
        try {
            ConsolePalette.Apply(window.Resources,valid);
            Check(((SolidColorBrush)window.Background).Color==valid.Colors["background"] && ((SolidColorBrush)other.Background).Color!=valid.Colors["background"],"live dynamic theme updates are isolated to the connected window");
            Check((CornerRadius)window.Resources["PanelRadius"]==new CornerRadius(24),"console corner radius updates alongside colors");
            ConsolePalette.Apply(window.Resources,null);
            Check(((SolidColorBrush)window.Background).Color==((SolidColorBrush)other.Background).Color,"fallback restores the whole default palette");
        } finally {other.Close();}
    }
    static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
