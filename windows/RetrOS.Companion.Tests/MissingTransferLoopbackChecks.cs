using System.IO;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Reflection;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.Json;
using System.Windows.Threading;
using RetrOS.Companion;

static class MissingTransferLoopbackChecks
{
    public static void Run()
    {
        using var receiver=new Receiver();
        var folder=Path.Combine(Path.GetTempPath(),"retros-missing-wire-"+Guid.NewGuid(),"snes");Directory.CreateDirectory(folder);
        var window=new MainWindow();
        try {
            using(var probe=new ProtocolClient(receiver.Device,Receiver.Token))Await(probe.Check(CancellationToken.None));
            foreach(var name in new[]{"Existing.dat","Arrives later.dat","Missing.dat"})File.WriteAllBytes(Path.Combine(folder,name),[1,2,3]);
            receiver.Put("snes/Existing.dat",[9,9,9]);
            receiver.Theme=ConsolePaletteChecks.Ember();
            window.Model.SelectedDevice=receiver.Device;
            typeof(MainWindow).GetField("token",BindingFlags.Instance|BindingFlags.NonPublic)!.SetValue(window,Receiver.Token);
            window.Model.InventorySupported=true;window.Model.Connected=true;
            Await(window.AddPaths([folder],"snes"));
            Console.WriteLine($"INFO staged {window.Model.Candidates.Count}, missing {window.Model.Queue.Count}, present {window.Model.AlreadyPresent}, fresh {window.Model.Phone.IsFresh}, connected {window.Model.Connected}: {window.Model.TransferStatus} / {window.Model.Phone.Status}");
            Check(window.Model.Candidates.Count==3 && window.Model.AlreadyPresent==1 && window.Model.Queue.Count==2,"authenticated drop preflight queues only two missing files");
            Check(window.Model.ThemeStatus=="Console theme synced" && ((System.Windows.Media.SolidColorBrush)window.Resources["Accent"]).Color==ConsolePaletteChecks.Parse(ConsolePaletteChecks.Ember()).Colors["accent"],"authenticated status applies the console theme");
            receiver.Remove("snes/Existing.dat");receiver.Put("snes/Arrives later.dat",[7,7,7]);
            Await(window.Send());
            Check(receiver.Uploads.Order().SequenceEqual(new[]{"snes/Existing.dat","snes/Missing.dat"}),
                "fresh pre-send inventory uploads a newly deleted destination and skips a newly arrived file");
            Check(receiver.Get("snes/Arrives later.dat").SequenceEqual(new byte[]{7,7,7}) && receiver.HashChecks==2,
                "presence-only skip preserves different same-size contents without claiming or attempting hash verification");
            Check(receiver.Uploads.All(path=>path.Count(c=>c=='/')==1) && window.Model.Queue.Count==0 && window.Model.Candidates.Count==3,
                "wire paths merge into the system root and completed candidates remain available");
            Await(window.Send());Check(receiver.Uploads.Count==2,"repeated Send performs no additional uploads");
            receiver.Theme=new {version=99};Await(window.Send());
            Check(window.Model.ThemeStatus.Contains("unavailable") && ((System.Windows.Media.SolidColorBrush)window.Resources["Accent"]).Color==System.Windows.Media.Color.FromRgb(98,226,208),"invalid console theme falls back completely without blocking transfers");
            receiver.Remove("snes/Missing.dat");receiver.FailInventory=true;
            Await(window.Send());
            Check(receiver.Uploads.Count==2 && window.Model.Candidates.Count==3 && window.Model.TransferStatus.Contains("Nothing was sent"),
                "failed pre-send inventory uploads nothing and retains the complete selection");
            receiver.FailInventory=false;receiver.BlockInventory=true;var reads=receiver.InventoryReads;
            var send=window.Send();Pump(()=>receiver.InventoryReads>reads);
            Check(!window.Model.CanForget && !window.Model.EmptyHint.Contains("already on the phone"),"preflight disables Forget and never displays an unverified all-present claim");
            typeof(MainWindow).GetMethod("CancelTransfer",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[window,new System.Windows.RoutedEventArgs()]);
            Await(send);
            Check(receiver.Uploads.Count==2 && window.Model.Candidates.Count==3 && window.Model.TransferStatus.Contains("cancelled"),
                "cancelled pre-send inventory sends nothing and retains all candidates");
            receiver.ReleaseInventory();
            PairStore.Save(new(receiver.Device.Fingerprint,Receiver.Token,"Synthetic test receiver"));
            receiver.BlockStatus=true;var checks=receiver.StatusReads;
            var reconnect=(Task)typeof(MainWindow).GetMethod("TryReconnect",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,null)!;
            Pump(()=>receiver.StatusReads>checks);
            typeof(MainWindow).GetMethod("ForgetDevice",BindingFlags.Instance|BindingFlags.NonPublic)!.Invoke(window,[window,new System.Windows.RoutedEventArgs()]);
            receiver.ReleaseStatus();Await(reconnect);
            Check(!window.Model.Connected && typeof(MainWindow).GetField("token",BindingFlags.Instance|BindingFlags.NonPublic)!.GetValue(window)==null,
                "a delayed reconnect cannot revive a forgotten connection");
            Console.WriteLine("All missing-only loopback TLS checks passed. Original synthetic bytes and a temporary test pairing only; no phone or real account accessed.");
        } finally {window.Close();PairStore.Forget(receiver.Device.Fingerprint);Directory.Delete(Path.GetDirectoryName(folder)!,true);}
    }
    static void Await(Task task){Pump(()=>task.IsCompleted);task.GetAwaiter().GetResult();}
    static void Pump(Func<bool> done)
    {
        var frame=new DispatcherFrame();var start=DateTime.UtcNow;
        var timer=new DispatcherTimer(TimeSpan.FromMilliseconds(10),DispatcherPriority.Background,(_,_)=>{if(done() || (DateTime.UtcNow-start).TotalSeconds>20)frame.Continue=false;},Dispatcher.CurrentDispatcher);
        Dispatcher.PushFrame(frame);timer.Stop();if(!done())throw new TimeoutException("Loopback check timed out");
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}

    internal sealed class Receiver:IDisposable
    {
        public const string Token="synthetic-missing-only-token";
        readonly TcpListener listener=new(IPAddress.Loopback,0);
        readonly CancellationTokenSource stop=new();
        readonly X509Certificate2 certificate;
        readonly object gate=new();
        readonly Dictionary<string,byte[]> files=new(StringComparer.OrdinalIgnoreCase);
        readonly List<string> uploads=[];
        readonly TaskCompletionSource release=new(TaskCreationOptions.RunContinuationsAsynchronously);
        readonly TaskCompletionSource releaseStatus=new(TaskCreationOptions.RunContinuationsAsynchronously);
        int epoch,reads,checks,statusReads;
        public Device Device {get;}
        public bool FailInventory,BlockInventory,BlockStatus;
        public object? Theme;
        public bool SlowUpload,HoldReceipt;
        public int ReceiptWaits;
        readonly TaskCompletionSource receipt=new(TaskCreationOptions.RunContinuationsAsynchronously);
        public int StatusReads=>Volatile.Read(ref statusReads);
        public int InventoryReads=>Volatile.Read(ref reads);
        public int HashChecks=>Volatile.Read(ref checks);
        public List<string> Uploads {get{lock(gate)return uploads.ToList();}}
        public Receiver()
        {
            using var rsa=RSA.Create(2048);
            var request=new CertificateRequest("CN=RetrOS local test",rsa,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);
            using var generated=request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1),DateTimeOffset.UtcNow.AddDays(1));
            // Windows SChannel needs an imported key; the temporary key is deleted on disposal.
            certificate=X509CertificateLoader.LoadPkcs12(generated.Export(X509ContentType.Pfx),null);
            listener.Start();Device=new("Synthetic receiver","127.0.0.1",((IPEndPoint)listener.LocalEndpoint).Port,Convert.ToHexString(SHA256.HashData(certificate.RawData)).ToLowerInvariant());
            _=Serve();
        }
        public void Put(string path,byte[] value){lock(gate){files[path]=value;epoch++;}}
        public void Remove(string path){lock(gate){files.Remove(path);epoch++;}}
        public byte[] Get(string path){lock(gate)return files[path];}
        public void ReleaseInventory(){BlockInventory=false;release.TrySetResult();}
        public void ReleaseStatus(){BlockStatus=false;releaseStatus.TrySetResult();}
        public void ReleaseReceipt(){HoldReceipt=false;receipt.TrySetResult();}
        async Task Serve()
        {
            try {while(!stop.IsCancellationRequested){var tcp=await listener.AcceptTcpClientAsync(stop.Token);_=Respond(tcp);}}
            catch(OperationCanceledException) {} catch(ObjectDisposedException) {}
        }
        async Task Respond(TcpClient tcp)
        {
            using(tcp)using(var stream=new SslStream(tcp.GetStream(),false))try {
                await stream.AuthenticateAsServerAsync(new SslServerAuthenticationOptions{ServerCertificate=certificate},stop.Token);
                var header=new List<byte>();var one=new byte[1];
                while(header.Count<32768) {
                    if(await stream.ReadAsync(one,stop.Token)==0)return;header.Add(one[0]);
                    if(header.Count>=4 && header.TakeLast(4).SequenceEqual(new byte[]{13,10,13,10}))break;
                }
                var lines=Encoding.ASCII.GetString(header.ToArray()).Split("\r\n");var route=lines[0].Split(' ');
                var headers=lines.Skip(1).Where(l=>l.Contains(':')).Select(l=>l.Split(':',2)).ToDictionary(p=>p[0],p=>p[1].Trim(),StringComparer.OrdinalIgnoreCase);
                if(headers.ContainsKey("Transfer-Encoding") || headers.ContainsKey("Expect") || route[2]!="HTTP/1.1")throw new Exception("Unexpected streaming headers");
                var length=headers.TryGetValue("Content-Length",out var size)?int.Parse(size):0;
                if(length>32*1024*1024)throw new Exception("Unexpected large test request");
                var body=new byte[length];var offset=0;
                while(offset<length) {var count=await stream.ReadAsync(body.AsMemory(offset,Math.Min(64*1024,length-offset)),stop.Token);if(count==0)throw new EndOfStreamException();offset+=count;if(SlowUpload && route[1]=="/v1/file")await Task.Delay(20,stop.Token);}
                var status=200;object result=new {ok=true};
                if(headers.GetValueOrDefault("Authorization")!="Bearer "+Token){status=401;result=new{message="Pairing required"};}
                else if(route[1]=="/v1/status") {Interlocked.Increment(ref statusReads);if(BlockStatus)await releaseStatus.Task.WaitAsync(stop.Token);lock(gate)result=new {inventory=1,librarySession="fixture:"+epoch,theme=Theme};}
                else if(route[1]=="/v1/library") {
                    Interlocked.Increment(ref reads);
                    if(BlockInventory)await release.Task.WaitAsync(stop.Token);
                    if(FailInventory){status=503;result=new {message="Synthetic inventory failure"};}
                    else lock(gate)result=new {snapshot=Guid.NewGuid().ToString(),session="fixture:"+epoch,created=DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),total=files.Count,offset=0,next=-1,files=files.Select(f=>new {path=f.Key,size=f.Value.Length}).ToArray()};
                } else if(route[1] is "/v1/check" or "/v1/file") {
                    var encoded=headers["X-RetrOS-Path"].Replace('-','+').Replace('_','/');encoded=encoded.PadRight((encoded.Length+3)/4*4,'=');
                    var path=Encoding.UTF8.GetString(Convert.FromBase64String(encoded));var hash=headers["X-RetrOS-SHA256"];
                    lock(gate) {
                        if(route[1]=="/v1/check") {Interlocked.Increment(ref checks);result=new {exists=files.ContainsKey(path),matches=files.TryGetValue(path,out var previous) && Convert.ToHexString(SHA256.HashData(previous)).Equals(hash,StringComparison.OrdinalIgnoreCase)};}
                        else if(files.ContainsKey(path) || !Convert.ToHexString(SHA256.HashData(body)).Equals(hash,StringComparison.OrdinalIgnoreCase)){status=409;result=new {message="Preserved conflict"};}
                        else {files.Add(path,body);uploads.Add(path);epoch++;result=new {sha256=hash};}
                    }
                } else if(route[1]!="/v1/scan"){status=404;result=new {message="Unknown endpoint"};}
                if(route[1]=="/v1/file" && HoldReceipt){Interlocked.Increment(ref ReceiptWaits);await receipt.Task.WaitAsync(stop.Token);}
                var payload=JsonSerializer.SerializeToUtf8Bytes(result);
                await stream.WriteAsync(Encoding.ASCII.GetBytes($"HTTP/1.1 {status} Result\r\nContent-Type: application/json\r\nContent-Length: {payload.Length}\r\nConnection: close\r\n\r\n"),stop.Token);
                await stream.WriteAsync(payload,stop.Token);
            } catch(Exception error) when(error is IOException or OperationCanceledException or System.Security.Authentication.AuthenticationException) {Console.WriteLine("INFO loopback response ended: "+error.GetType().Name+" "+error.Message);}
        }
        public void Dispose(){stop.Cancel();listener.Stop();certificate.Dispose();stop.Dispose();}
    }
}
