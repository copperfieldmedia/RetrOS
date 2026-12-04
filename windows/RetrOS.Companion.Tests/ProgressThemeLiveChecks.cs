using System.IO;
using System.Reflection;
using System.Security.Cryptography;
using System.Text.Json;
using System.Windows.Media;
using System.Windows.Threading;
using RetrOS.Companion;

static class ProgressThemeLiveChecks
{
    public static void Run(string configurationPath)
    {
        using var config=JsonDocument.Parse(File.ReadAllText(configurationPath));var data=config.RootElement;
        using var deadline=new CancellationTokenSource(TimeSpan.FromMinutes(5));
        var device=Await(Discovery.Probe(data.GetProperty("address").GetString()!,43822,deadline.Token));
        Check(device.Identity==data.GetProperty("identity").GetString(),"live phone identity matches the authorised console");
        using var client=new ProtocolClient(device,PairStore.Load(device.Fingerprint)?.Token ?? throw new Exception("Pairing required"));
        var status=Await(client.Check(deadline.Token));Check(status.Theme!=null,"updated Android exposes a valid presentation-only palette");
        using(var anonymous=new ProtocolClient(device)) {
            var denied=false;try {Await(anonymous.Check(deadline.Token));}catch(InvalidOperationException){denied=true;}
            Check(denied,"unpaired requests cannot read the theme-bearing status");
        }
        var before=Await(client.Library(deadline.Token));
        const string remote="unsorted/RetrOS transfer progress 20261113.dat";
        Check(before.Files.All(f=>f.Path!=remote),"original progress fixture destination is absent");
        var source=data.GetProperty("fixtureSource").GetString()!;
        Check(new FileInfo(source).Length==64*1024*1024,"live fixture is exactly 64 MiB of original test data");
        var window=new MainWindow();
        try {
            window.Model.SelectedDevice=device;
            Await((Task)typeof(MainWindow).GetMethod("TryReconnect",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,null)!);
            Pump(()=>window.Model.Connected && window.Model.Phone.IsFresh);
            Check(window.Model.ThemeStatus.StartsWith("Console theme") && ConsolePalette.Roles.All(role=>((SolidColorBrush)window.Resources[char.ToUpperInvariant(role[0])+role[1..]]).Color==status.Theme!.Colors[role]),
                "all desktop color roles match the connected phone palette");
            Await(window.AddPaths([source],"unsorted"));
            Check(window.Model.Queue.Single().RelativePath==remote,"live missing-only queue contains exactly the original fixture");
            var sawRate=false;var sawEstimate=false;var sawVerification=false;var partial=false;
            window.Model.Meter.PropertyChanged+=(_,_)=>{
                sawRate|=window.Model.Meter.Speed!="—";sawEstimate|=window.Model.Meter.Remaining.StartsWith("~");
                sawVerification|=window.Model.Meter.Phase=="Verifying";partial|=window.Model.Meter.Percent is >0 and <100;
            };
            Await(window.Send());
            Console.WriteLine($"INFO live result: percent={window.Model.Meter.Percent}, verified={window.Model.Meter.VerifiedFiles}, sent={window.Model.Meter.SentBytes}, phase={window.Model.Meter.Phase}, status={window.Model.TransferStatus}");
            foreach(var file in window.Model.Queue)Console.WriteLine("INFO queued fixture: "+file.Status);
            Check(window.Model.Meter.Percent==100 && window.Model.Meter.VerifiedFiles==1 && window.Model.Meter.SentBytes==64*1024*1024,"physical LAN transfer completes aggregate bytes only after acknowledgement");
            Check(sawRate && sawEstimate && partial,"physical transfer produced nonzero progress, speed and estimated remaining time");
            var after=Await(client.Library(deadline.Token));
            Check(after.Files.Count==before.Files.Count+1 && before.Files.All(f=>after.Files.Contains(f)) && after.Files.Any(f=>f.Path==remote && f.Size==64*1024*1024),
                "physical transfer adds only its test file and preserves existing paths and sizes");
            using var input=File.OpenRead(source);
            File.WriteAllText(data.GetProperty("evidenceOutput").GetString()!,JsonSerializer.Serialize(new {
                phoneFilesBefore=before.Files.Count,phoneFilesAfter=after.Files.Count,path=remote,sha256=Convert.ToHexString(SHA256.HashData(input)),
                transferredBytes=window.Model.Meter.SentBytes,observedSpeed=sawRate,observedEstimate=sawEstimate,observedVerification=sawVerification,
                allThemeRolesMatched=true,theme=ConsolePalette.Roles.ToDictionary(k=>k,k=>status.Theme!.Colors[k].ToString()),radius=status.Theme!.Radius
            },new JsonSerializerOptions{WriteIndented=true}));
            Console.WriteLine("All physical progress/theme checks passed. Original fixture awaits independent checksum verification and cleanup.");
        } finally {window.Model.IsSending=false;window.Close();}
    }
    static T Await<T>(Task<T> task){Pump(()=>task.IsCompleted);return task.GetAwaiter().GetResult();}
    static void Await(Task task){Pump(()=>task.IsCompleted);task.GetAwaiter().GetResult();}
    static void Pump(Func<bool> done) {
        var frame=new DispatcherFrame();var start=DateTime.UtcNow;
        var timer=new DispatcherTimer(TimeSpan.FromMilliseconds(15),DispatcherPriority.Background,(_,_)=>{if(done() || (DateTime.UtcNow-start).TotalSeconds>240)frame.Continue=false;},Dispatcher.CurrentDispatcher);
        Dispatcher.PushFrame(frame);timer.Stop();if(!done())throw new TimeoutException("Live progress/theme check timed out");
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
