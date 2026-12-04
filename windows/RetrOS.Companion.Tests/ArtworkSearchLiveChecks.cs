using System.Text.Json;
using RetrOS.Companion;

// Explicit opt-in: searches one known game through the existing paired phone.
// Does not adopt artwork, replace the user's batch queue or read credential values.
static class ArtworkSearchLiveChecks
{
    public static async Task Run(string address)
    {
        using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(3));var cancel=timeout.Token;
        var device=await Discovery.Probe(address,43822,cancel);
        var pair=PairStore.Load(device.Fingerprint) ?? throw new Exception("Existing pairing required");
        using var client=new ProtocolClient(device,pair.Token);
        var before=await client.Console("scrape/status",new{},cancel);
        string snapshot="";int offset=0;JsonElement? game=null;
        do {
            var page=await client.Console("games",new{snapshot,offset},cancel);
            snapshot=page.GetProperty("snapshot").GetString()!;
            foreach(var item in page.GetProperty("games").EnumerateArray())
                if(item.GetProperty("system").GetString()=="snes" && item.GetProperty("title").GetString()!.StartsWith("F-Zero",StringComparison.OrdinalIgnoreCase)) {game=item.Clone();break;}
            offset=page.GetProperty("next").GetInt32();
        }while(game==null && offset!=-1);
        if(game is not JsonElement found)throw new Exception("F-Zero SNES test entry is unavailable");
        var result=await client.Console("scrape/search",new{id=found.GetProperty("id").GetString(),provider="screenscraper"},cancel);
        var matches=result.GetProperty("matches").EnumerateArray().ToArray();
        if(matches.Length==0)throw new Exception("The live provider returned no match");
        var covered=matches.FirstOrDefault(m=>m.GetProperty("hasArtwork").GetBoolean());
        if(covered.ValueKind==JsonValueKind.Undefined)throw new Exception("The live match has no cover");
        var preview=await client.Console("scrape/preview",new{token=covered.GetProperty("token").GetString()},cancel);
        var bytes=Convert.FromBase64String(preview.GetProperty("data").GetString()!);
        if(bytes.Length is <100 or >262144 || bytes[0]!=255 || bytes[1]!=216)throw new Exception("Invalid artwork preview");
        var after=await client.Console("scrape/status",new{},cancel);
        if(after.GetRawText()!=before.GetRawText())throw new Exception("The saved batch changed during this read-only check");
        Console.WriteLine($"PASS ScreenScraper: normalized game search returned {matches.Length} matches and a valid JPEG preview; queue and artwork unchanged.");
    }
}
