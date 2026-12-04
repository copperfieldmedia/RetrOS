using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using RetrOS.Companion;

// Writes/deletes only a uniquely named authored fixture. Restores any temporary theme change.
static class ConsoleFixtureLiveChecks
{
    public static async Task Run(string address)
    {
        using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(5));var ct=timeout.Token;
        var device=await Discovery.Probe(address,43822,ct);
        var pair=PairStore.Load(device.Fingerprint) ?? throw new Exception("Existing pairing required");
        using var client=new ProtocolClient(device,pair.Token);
        var name="RetrOS authored library check "+Guid.NewGuid().ToString("N");
        var path="gb/"+name+".gb";var local=Path.Combine(Path.GetTempPath(),name+".gb");
        string? gameId=null;JsonElement? changedTheme=null;
        var original=await client.Console("settings",new{},ct);
        await File.WriteAllBytesAsync(local,System.Text.Encoding.UTF8.GetBytes("RetrOS authored transfer/deletion test fixture. Not a commercial game."),ct);
        try {
            var upload=await client.Send(local,path,new ImmediateProgress(_=>{}),ct);
            await client.Console("scan",new{},ct);
            JsonElement? game=null;
            for(var attempt=0;attempt<12 && game==null;attempt++) {
                if(attempt>0)await Task.Delay(1500,ct);
                game=await Find(client,name,ct);
            }
            Require(game!=null,"Transferred fixture automatically appears in the device library");
            gameId=game!.Value.GetProperty("id").GetString()!;
            await client.Console("game/update",new{id=gameId,title=name+" edited",favourite=true},ct);
            game=await Find(client,name,ct);
            Require(game?.GetProperty("title").GetString()==name+" edited" && game.Value.GetProperty("favourite").GetBoolean(),"Companion edits persist in the actual library");
            var plan=await client.Console("delete/plan",new{ids=new[]{gameId}},ct);
            Require(plan.GetProperty("files").GetArrayLength()==1 && plan.GetProperty("files")[0].GetString()!.Contains(name),"Deletion review names only the authored fixture");
            var token=plan.GetProperty("token").GetString();
            var denied=false;try {await client.Console("delete/commit",new{token,confirmed=false},ct);}catch(InvalidOperationException){denied=true;}
            Require(denied && await Find(client,name,ct)!=null,"Declining deletion retains the file and library entry");
            var theme=JsonNode.Parse(original.GetProperty("theme").GetRawText())!;
            theme["reducedMotion"]=!theme["reducedMotion"]!.GetValue<bool>();
            changedTheme=await client.Console("theme/save",new{revision=original.GetProperty("revision").GetString(),theme},ct);
            Require(changedTheme.Value.GetProperty("theme").GetProperty("reducedMotion").GetBoolean()==theme["reducedMotion"]!.GetValue<bool>(),"Companion background changes reach the device");
            var restored=await client.Console("theme/save",new{revision=changedTheme.Value.GetProperty("revision").GetString(),theme=original.GetProperty("theme")},ct);
            Require(restored.GetProperty("revision").GetString()==original.GetProperty("revision").GetString(),"Original theme restored exactly");changedTheme=null;
            var deleted=await client.Console("delete/commit",new{token,confirmed=true},ct);
            Require(deleted.GetProperty("deleted").GetInt32()==1 && await Find(client,name,ct)==null,"Confirmed deletion removes fixture and visible library entry");gameId=null;
            var replayDenied=false;try{await client.Console("delete/commit",new{token,confirmed=true},ct);}catch(InvalidOperationException){replayDenied=true;}
            Require(replayDenied,"Deletion confirmations cannot be replayed");
            Console.WriteLine("PASS live fixture: verified transfer, automatic scan, metadata, declined/confirmed deletion, theme apply/restore. Existing games and accounts untouched.");
        }finally {
            if(changedTheme is JsonElement changed)await client.Console("theme/save",new{revision=changed.GetProperty("revision").GetString(),theme=original.GetProperty("theme")},CancellationToken.None);
            if(gameId!=null) {
                var remaining=await Find(client,name,CancellationToken.None);
                if(remaining?.GetProperty("id").GetString()==gameId) {
                    var plan=await client.Console("delete/plan",new{ids=new[]{gameId}},CancellationToken.None);
                    if(plan.GetProperty("files").GetArrayLength()==1 && plan.GetProperty("files")[0].GetString()!.Contains(name))
                        await client.Console("delete/commit",new{token=plan.GetProperty("token").GetString(),confirmed=true},CancellationToken.None);
                }
            }
            File.Delete(local);
        }
    }
    static async Task<JsonElement?> Find(ProtocolClient client,string name,CancellationToken ct) {
        int offset=0;string snapshot="";
        do {
            var page=await client.Console("games",new{offset,snapshot},ct);snapshot=page.GetProperty("snapshot").GetString()!;
            foreach(var game in page.GetProperty("games").EnumerateArray())if(game.GetProperty("path").GetString()!.EndsWith(name+".gb",StringComparison.Ordinal))return game.Clone();
            offset=page.GetProperty("next").GetInt32();
        }while(offset!=-1);
        return null;
    }
    static void Require(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
