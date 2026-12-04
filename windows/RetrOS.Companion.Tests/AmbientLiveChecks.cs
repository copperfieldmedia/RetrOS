using System.IO;
using System.Text.Json;
using RetrOS.Companion;

// Opt-in, read-only check against the user's already paired console. No library,
// credentials, pairing records or phone settings are written by this check.
static class AmbientLiveChecks
{
    public static async Task Run(string configurationPath)
    {
        using var config=JsonDocument.Parse(File.ReadAllText(configurationPath));var data=config.RootElement;
        using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(30));
        var device=await Discovery.Probe(data.GetProperty("address").GetString()!,43822,timeout.Token);
        if(data.TryGetProperty("identity",out var identity))
            Check(device.Identity==identity.GetString(),"console identity matches the authorised device");
        var pair=PairStore.Load(device.Fingerprint) ?? throw new Exception("Existing pairing required");
        Check(pair.Fingerprint==device.Fingerprint,"console certificate matches an existing protected pairing");
        using var client=new ProtocolClient(device,pair.Token);
        var palette=(await client.Check(timeout.Token)).Theme ?? throw new Exception("Missing theme");
        var scene=palette.Ambient ?? throw new Exception("Missing or rejected background");
        var actual=JsonSerializer.SerializeToElement(new {
            style=scene.Style,symbolSet=scene.SymbolSet,symbolMotion=scene.SymbolMotion,symbolColors=scene.SymbolColors,
            symbolColor=scene.SymbolColor.ToString(),symbolSecondary=scene.SymbolSecondary.ToString(),
            symbolCount=scene.SymbolCount,symbolSize=scene.SymbolSize,symbolGlow=scene.SymbolGlow,symbolOpacity=scene.SymbolOpacity,
            symbolRotation=scene.SymbolRotation,intensity=scene.Intensity,speed=scene.Speed,panelOpacity=scene.PanelOpacity,
            reducedMotion=scene.ReducedMotion,lowPower=scene.LowPower,
            studioEnabled=scene.Studio?.Enabled,studioDensity=scene.Studio?.Density,
            studioQuality=scene.Studio?.Quality,studioPacks=scene.Studio?.Packs.Length
        });
        foreach(var property in data.GetProperty("expected").EnumerateObject()) {
            var value=actual.GetProperty(property.Name);
            var equal=value.ValueKind==JsonValueKind.Number && property.Value.ValueKind==JsonValueKind.Number
                ? Math.Abs(value.GetDouble()-property.Value.GetDouble())<.0001
                : value.ToString()==property.Value.ToString();
            Check(equal,"saved phone setting reaches companion: "+property.Name);
        }
        using var anonymous=new ProtocolClient(device);
        var denied=false;try {await anonymous.Check(timeout.Token);}catch(InvalidOperationException){denied=true;}
        Check(denied,"background remains behind authenticated status");
        File.WriteAllText(data.GetProperty("evidenceOutput").GetString()!,JsonSerializer.Serialize(actual,new JsonSerializerOptions{WriteIndented=true}));
        Console.WriteLine("Read-only physical background checks passed; no files transferred.");
    }
    static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
