using System.IO;
using System.Reflection;
using System.Text.Json;
using System.Windows.Threading;
using RetrOS.Companion;

static class MissingTransferLiveChecks
{
    // Opt-in real-device test: reads an authorised system folder and sends only original tiny data fixtures.
    public static void Run(string configurationPath)
    {
        using var config=JsonDocument.Parse(File.ReadAllText(configurationPath));var configuration=config.RootElement;
        using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(3));
        var device=Await(Discovery.Probe(configuration.GetProperty("address").GetString()!,43822,timeout.Token));
        Check(device.Identity==configuration.GetProperty("identity").GetString(),"live phone identity matches the authorised device");
        var token=PairStore.Load(device.Fingerprint)?.Token ?? throw new Exception("Pairing required");
        using var client=new ProtocolClient(device,token);
        var before=Await(client.Library(timeout.Token));
        var window=new MainWindow();
        var fixture=Path.Combine(Path.GetTempPath(),"retros-missing-live-"+Guid.NewGuid());Directory.CreateDirectory(fixture);
        try {
            window.Model.SelectedDevice=device;
            Await((Task)typeof(MainWindow).GetMethod("TryReconnect",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,null)!);
            Pump(()=>window.Model.Connected && window.Model.Phone.IsFresh);
            Await(window.AddPaths([configuration.GetProperty("systemFolder").GetString()!],"snes"));
            var expected=before.Files.Count(f=>f.Folder.Equals("snes",StringComparison.OrdinalIgnoreCase));
            Check(expected>100 && window.Model.Candidates.Count==expected && window.Model.AlreadyPresent==expected && window.Model.Queue.Count==0,
                "whole real SNES folder skips every existing destination without nesting or sending");
            Await(window.Send());
            Check(window.Model.Queue.Count==0 && window.Model.TransferStatus.Contains("Nothing was transferred"),"Send rechecks an all-present selection and uploads nothing");
            var afterSkip=Await(client.Library(timeout.Token));
            Check(Same(before,afterSkip),"all-present Send leaves the complete phone file inventory unchanged");
            if(configuration.TryGetProperty("readOnly",out var readOnly) && readOnly.GetBoolean()) {
                File.WriteAllText(configuration.GetProperty("evidenceOutput").GetString()!,JsonSerializer.Serialize(new {
                    existingSnesFilesSkipped=expected,phoneFilesBefore=before.Files.Count,phoneFilesAfter=afterSkip.Files.Count,
                    noExtraSystemFolder=true,allPresentSentNothing=true,readOnly=true
                },new JsonSerializerOptions{WriteIndented=true}));
                Console.WriteLine($"All read-only live missing checks passed; {expected} existing SNES files skipped. No fixture uploaded.");return;
            }
            window.Model.ClearPlan();
            var root=Path.Combine(fixture,"snes");Directory.CreateDirectory(root);
            var existing=before.Files.First(f=>f.Folder=="snes" && f.Path.Count(c=>c=='/')==1);
            File.WriteAllBytes(Path.Combine(root,Path.GetFileName(existing.Path)),[1,2,3]);
            var name=configuration.GetProperty("fixtureName").GetString()!;
            Check(name.StartsWith("RetrOS missing test ") && name.EndsWith(".dat") && !name.Contains('/') && !name.Contains('\\'),"fixture name is confined to an original data file");
            var local=Path.Combine(root,name);File.WriteAllText(local,"Original RetrOS missing-only transfer fixture.\n");
            Await(window.AddPaths([root],"snes"));
            Check(window.Model.Candidates.Count==2 && window.Model.AlreadyPresent==1 && window.Model.DifferentSize==1 && window.Model.Queue.Single().RelativePath=="snes/"+name,
                "mixed drop preserves the different-size existing path and queues only the missing file at the system root");
            Await(window.Send());
            var after=Await(client.Library(timeout.Token));
            Check(after.Files.Count==before.Files.Count+1 && before.Files.All(f=>after.Files.Contains(f)) && after.Files.Any(f=>f.Path=="snes/"+name && f.Size==new FileInfo(local).Length),
                "real Send adds exactly the one missing file without an extra system subfolder");
            Check(window.Model.Candidates.Count==2 && window.Model.Queue.Count==0 && window.Model.AlreadyPresent==2,"post-transfer refresh hides present files while retaining the selection");
            Await(window.Send());
            Check(Same(after,Await(client.Library(timeout.Token))),"repeating Send transfers nothing after the missing file arrives");
            File.WriteAllText(configuration.GetProperty("evidenceOutput").GetString()!,JsonSerializer.Serialize(new {
                existingSnesFilesSkipped=expected,phoneFilesBefore=before.Files.Count,phoneFilesAfter=after.Files.Count,
                newPath="snes/"+name,newHash=Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(File.ReadAllBytes(local))),
                preservedPath=existing.Path,onlyMissingTransferred=true,noExtraSystemFolder=true,repeatSentNothing=true
            },new JsonSerializerOptions{WriteIndented=true}));
            Console.WriteLine($"All live missing-only checks passed; {expected} existing SNES files skipped, one original data fixture added for verified cleanup.");
        } finally {window.Close();Directory.Delete(fixture,true);}
    }
    static bool Same(PhoneSnapshot a,PhoneSnapshot b)=>a.Files.OrderBy(f=>f.Path).SequenceEqual(b.Files.OrderBy(f=>f.Path));
    static T Await<T>(Task<T> task){Pump(()=>task.IsCompleted);return task.GetAwaiter().GetResult();}
    static void Await(Task task){Pump(()=>task.IsCompleted);task.GetAwaiter().GetResult();}
    static void Pump(Func<bool> done)
    {
        var frame=new DispatcherFrame();var start=DateTime.UtcNow;
        var timer=new DispatcherTimer(TimeSpan.FromMilliseconds(15),DispatcherPriority.Background,(_,_)=>{if(done() || (DateTime.UtcNow-start).TotalSeconds>120)frame.Continue=false;},Dispatcher.CurrentDispatcher);
        Dispatcher.PushFrame(frame);timer.Stop();if(!done())throw new TimeoutException("Live missing-only check timed out");
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
