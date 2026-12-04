using System.IO;
using System.Text.Json;
using RetrOS.Companion;

// Uses an existing DPAPI-protected pairing. Does not read back credentials or alter ROMs.
static class ConsoleManagementLiveChecks
{
    public static async Task Run(string address)
    {
        using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(3));var cancellation=timeout.Token;
        var device=await Discovery.Probe(address,43822,cancellation);
        var pair=PairStore.Load(device.Fingerprint) ?? throw new Exception("Existing console pairing required");
        using var client=new ProtocolClient(device,pair.Token);
        using var anonymous=new ProtocolClient(device);
        await Rejected(()=>anonymous.Console("games",new{},cancellation),"unpaired library management rejected");
        var settings=await client.Console("settings",new{},cancellation);
        Check(settings.GetProperty("revision").GetString()!.Length==64,"versioned console theme returned");
        Check(settings.GetProperty("systems").GetArrayLength()>20 && settings.GetProperty("packs").GetArrayLength()>0,"system and background catalogues available");
        await Rejected(()=>client.Console("theme/save",new{revision=new string('0',64),theme=settings.GetProperty("theme")},cancellation),"stale theme writes rejected");
        await Rejected(()=>client.Console("settings/save",new{values=new{arbitrary_setting="true"}},cancellation),"settings outside the management allowlist rejected");
        await Rejected(()=>client.Console("delete/commit",new{token="not-a-plan",confirmed=false},cancellation),"deletion requires reviewed confirmation");
        await Rejected(()=>client.Console("delete/plan",new{ids=new[]{"not-a-game"}},cancellation),"unknown game cannot produce a deletion plan");
        var accounts=await client.Console("accounts",new{},cancellation);
        foreach(var provider in accounts.GetProperty("providers").EnumerateArray())
        foreach(var field in provider.GetProperty("fields").EnumerateArray())
            Check(field.EnumerateObject().Select(p=>p.Name).Order().SequenceEqual(new[]{"configured","key","label","secret"}),"account form contains metadata only");
        var ids=new HashSet<string>();var systems=new Dictionary<string,int>();JsonElement? cover=null;string snapshot="";int offset=0,total=-1;
        do {
            var page=await client.Console("games",new{offset,snapshot},cancellation);
            if(offset==0){snapshot=page.GetProperty("snapshot").GetString()!;total=page.GetProperty("total").GetInt32();}
            Check(page.GetProperty("snapshot").GetString()==snapshot && page.GetProperty("total").GetInt32()==total,"library pagination remains consistent");
            foreach(var game in page.GetProperty("games").EnumerateArray()) {
                Check(ids.Add(game.GetProperty("id").GetString()!),"game appears once in the library");
                var system=game.GetProperty("system").GetString()!;systems[system]=systems.GetValueOrDefault(system)+1;
                if(cover==null && game.GetProperty("artwork").GetString()!.Length==64)cover=game.Clone();
            }
            offset=page.GetProperty("next").GetInt32();
        }while(offset!=-1);
        Check(ids.Count==total && total>0,"complete populated device library received");
        if(cover is JsonElement chosen) {
            var artwork=await client.Console("artwork",new{id=chosen.GetProperty("id").GetString(),key=chosen.GetProperty("artwork").GetString()},cancellation);
            var bytes=Convert.FromBase64String(artwork.GetProperty("data").GetString()!);
            Check(bytes.Length is >100 and <=262144 && bytes[0]==255 && bytes[1]==216,"real artwork delivered as a bounded JPEG thumbnail");
            await Rejected(()=>client.Console("artwork",new{id=chosen.GetProperty("id").GetString(),key=new string('0',64)},cancellation),"stale artwork identity rejected");
        }
        var after=await client.Console("settings",new{},cancellation);
        Check(after.GetProperty("revision").GetString()==settings.GetProperty("revision").GetString(),"negative checks preserve the console theme");
        Console.WriteLine($"PASS console management: {total} unique games, private account metadata, paged library and artwork; no ROM or credential changes.");
        Console.WriteLine("Library systems: "+string.Join(", ",systems.OrderBy(p=>p.Key).Select(p=>$"{p.Key}={p.Value}")));
    }
    static async Task Rejected(Func<Task<JsonElement>> operation,string name){var rejected=false;try{await operation();}catch(InvalidOperationException){rejected=true;}Check(rejected,name);}
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);}
}
