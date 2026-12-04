using System.Net;
using System.IO;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using RetrOS.Companion;

if(args.Length==3 && args[0]=="--backup-device"){
    using var timeout=new CancellationTokenSource(TimeSpan.FromMinutes(35));
    var device=await Discovery.Probe(args[1],43822,timeout.Token);
    var pair=PairStore.Load(device.Fingerprint) ?? throw new InvalidOperationException("Pairing required");
    using var client=new ProtocolClient(device,pair.Token);
    Directory.CreateDirectory(args[2]);
    foreach(var kind in new[]{"states","scrapes"}){
        var path=Path.Combine(args[2],kind+".zip");
        await client.BackupAsync(kind,path,false,timeout.Token);
        using(var zip=System.IO.Compression.ZipFile.OpenRead(path)){
            var manifest=zip.GetEntry("manifest.json") ?? throw new InvalidDataException("Missing backup manifest");
            using var stream=manifest.Open();using var json=JsonDocument.Parse(stream);
            if(json.RootElement.GetProperty("type").GetString()!=kind)throw new InvalidDataException("Wrong backup type");
            Console.WriteLine(kind+" items="+json.RootElement.GetProperty("items").GetArrayLength()+" bytes="+new FileInfo(path).Length);
        }
        Console.WriteLine(await client.BackupAsync(kind,path,true,timeout.Token));
    }
    return;
}

if(args.Length==2 && args[0]=="--artwork-device") {
    await ArtworkSearchLiveChecks.Run(args[1]);return;
}
if(args.Length==2 && args[0]=="--console-fixture") {
    await ConsoleFixtureLiveChecks.Run(args[1]);return;
}
if(args.Length==2 && args[0]=="--console-device") {
    await ConsoleManagementLiveChecks.Run(args[1]);return;
}
if(args.Length==3 && args[0]=="--console-ui") {
    await ConsoleManagerUiChecks.Run(args[1],args[2]);return;
}

if(args.Length==2 && args[0]=="--ambient-device") {
    await AmbientLiveChecks.Run(args[1]);return;
}
if(args.Length==2 && args[0]=="--missing-device") {
    await DisplayBindingChecks.Run(()=>MissingTransferLiveChecks.Run(args[1]));return;
}
if(args.Length==1 && args[0]=="--missing-loopback") {
    await DisplayBindingChecks.Run(MissingTransferLoopbackChecks.Run);return;
}
if(args.Length==1 && args[0]=="--progress-loopback") {
    await DisplayBindingChecks.Run(ProgressTransportChecks.Run);return;
}
if(args.Length==2 && args[0]=="--progress-device") {
    await DisplayBindingChecks.Run(()=>ProgressThemeLiveChecks.Run(args[1]));return;
}
await OfflineChecks.Run();
await PhoneLibraryChecks.Run();
await MissingTransferChecks.Run();
TransferMeterChecks.Run();
await DisplayBindingChecks.Run();
if(args.Length==1 && args[0]=="--offline") {
    Console.WriteLine("All offline companion checks passed. No windows opened; no network, account or pairing storage accessed.");
    return;
}

static void Check(bool value,string message){if(!value)throw new Exception(message);Console.WriteLine("PASS "+message);}
Check(Discovery.ValidFingerprint(new string('a',64)),"valid device identity");
Check(!Discovery.ValidFingerprint("../untrusted"),"reject invalid identity");
var fakePair=new PairRecord(new string('f',64),Convert.ToHexString(RandomNumberGenerator.GetBytes(32)),"Test fixture");
PairStore.Save(fakePair);Check(PairStore.Load(fakePair.Fingerprint)==fakePair,"Windows DPAPI pairing round trip");PairStore.Forget(fakePair.Fingerprint);Check(PairStore.Load(fakePair.Fingerprint)==null,"forget paired computer");

// Exercise the real discovery client against a loopback UDP responder. This does
// not prove Wi-Fi broadcast works through a physical router or Android emulator NAT.
using(var responder=new UdpClient(new IPEndPoint(IPAddress.Any,Discovery.Port))) {
    using var stop=new CancellationTokenSource(3000);
    var serve=Task.Run(async ()=>{
        try {while(!stop.IsCancellationRequested){var query=await responder.ReceiveAsync(stop.Token);var text=Encoding.ASCII.GetString(query.Buffer);var nonce=text.Split(' ').Last();var bytes=JsonSerializer.SerializeToUtf8Bytes(new {protocol=1,nonce,name="RetrOS test device",port=43822,fingerprint=new string('a',64)});await responder.SendAsync(bytes,query.RemoteEndPoint,stop.Token);}}
        catch(OperationCanceledException) {}
    });
    var devices=await Discovery.Find(stop.Token);Check(devices.Any(d=>d.Name=="RetrOS test device"),"UDP broadcast discovery and nonce response");stop.Cancel();await serve;
}

if(args.Length==2 && args[0] is "--device" or "--inventory") {
    using var document=JsonDocument.Parse(await File.ReadAllTextAsync(args[1]));var configuration=document.RootElement;
    using var deadline=new CancellationTokenSource(TimeSpan.FromMinutes(5));var cancellation=deadline.Token;
    var device=await Discovery.Probe(configuration.GetProperty("address").GetString()!,configuration.GetProperty("port").GetInt32(),cancellation);
    Check(device.Identity==configuration.GetProperty("identity").GetString(),"TLS identity matches Android screen");
    if(configuration.TryGetProperty("requireDiscovery",out var requireDiscovery) && requireDiscovery.GetBoolean()) {
        var found=false;
        // UDP is lossy; exercise the same repeated discovery used by the UI.
        for(var attempt=0;attempt<3 && !found;attempt++) {
            var discovered=await Discovery.Find(cancellation);
            found=discovered.Any(candidate=>candidate.Fingerprint==device.Fingerprint);
            if(!found)await Task.Delay(500,cancellation);
        }
        Check(found,"actual Android receiver discovered by LAN broadcast");
    }
    using(var anonymous=new ProtocolClient(device)) {
        var denied=false;try {await anonymous.Check(cancellation);}catch(InvalidOperationException){denied=true;}Check(denied,"unpaired access rejected");
    }
    string token;
    if(configuration.TryGetProperty("code",out var code)) {
        using var pairing=new ProtocolClient(device);token=await pairing.Pair(code.GetString()!,cancellation);PairStore.Save(new(device.Fingerprint,token,device.Name));
    } else token=PairStore.Load(device.Fingerprint)?.Token ?? throw new Exception("Pairing required");
    using var client=new ProtocolClient(device,token);await client.Check(cancellation);Check(true,"paired encrypted connection");
    using(var wrong=new ProtocolClient(device with {Fingerprint=new string('0',64)},token)) {
        var denied=false;try{await wrong.Check(cancellation);}catch(System.Net.Http.HttpRequestException){denied=true;}Check(denied,"certificate change rejected");
    }
    if(args[0]=="--inventory") {await InventoryLiveChecks.Run(device,token,configuration,cancellation);Console.WriteLine("All live inventory checks passed.");return;}
    foreach(var file in configuration.GetProperty("files").EnumerateArray()) {
        var source=file.GetProperty("source").GetString()!;var destination=file.GetProperty("destination").GetString()!;
        await client.Send(source,destination,new ImmediateProgress(_=>{}),cancellation);Check(true,"file upload and remote checksum verification");
        await client.Send(source,destination,new ImmediateProgress(_=>{}),cancellation);Check(true,"retry recognises identical destination without overwrite");
    }
    if(configuration.TryGetProperty("negativeTests",out var negative) && negative.GetBoolean()) {
        var temp=Path.Combine(Path.GetTempPath(),"retros-transfer-"+Guid.NewGuid()+".bin");
        try {
            await File.WriteAllBytesAsync(temp,[1,2,3,4,5],cancellation);
            var existing=configuration.GetProperty("files")[0].GetProperty("destination").GetString()!;
            bool conflict=false;try {await client.Send(temp,existing,new ImmediateProgress(_=>{}),cancellation);}catch(InvalidOperationException){conflict=true;}
            Check(conflict,"different existing content is never overwritten");
            await File.WriteAllBytesAsync(temp,new byte[32*1024*1024],cancellation);
            using var cancelled=CancellationTokenSource.CreateLinkedTokenSource(cancellation);
            bool interrupted=false;try {await client.Send(temp,"NES/Cancelled transfer.nes",new ImmediateProgress(p=>{if(p.Item3=="Sending" && p.Item1>0)cancelled.Cancel();}),cancelled.Token);}catch(OperationCanceledException){interrupted=true;}
            Check(interrupted,"active upload cancellation reaches HTTP transport");
            var handler=new System.Net.Http.HttpClientHandler {UseProxy=false,AllowAutoRedirect=false,ServerCertificateCustomValidationCallback=(_,cert,_,_)=>cert!=null && CryptographicOperations.FixedTimeEquals(SHA256.HashData(cert.RawData),Convert.FromHexString(device.Fingerprint))};
            using var raw=new System.Net.Http.HttpClient(handler){BaseAddress=new Uri($"https://{device.Address}:{device.Port}")};raw.DefaultRequestHeaders.Authorization=new("Bearer",token);
            await Task.Delay(1500,cancellation);
            var encoded=Convert.ToBase64String(Encoding.UTF8.GetBytes("NES/Bad checksum.nes")).TrimEnd('=').Replace('+','-').Replace('/','_');
            int rejectedStatus=0;
            for(int attempt=0;attempt<20;attempt++) {
                using var request=new System.Net.Http.HttpRequestMessage(System.Net.Http.HttpMethod.Put,"/v1/file"){Content=new System.Net.Http.ByteArrayContent([1,2,3,4])};request.Headers.Add("X-RetrOS-Path",encoded);request.Headers.Add("X-RetrOS-SHA256",new string('0',64));
                using var rejected=await raw.SendAsync(request,cancellation);rejectedStatus=(int)rejected.StatusCode;
                if(rejectedStatus!=409)break;await Task.Delay(1000,cancellation);
            }
            Check(rejectedStatus==422,$"checksum mismatch is rejected (HTTP {rejectedStatus})");
        } finally {File.Delete(temp);}
    }
    await client.Scan(cancellation);Check(true,"Android library scan requested");
}
Console.WriteLine("All requested companion checks passed.");
sealed class ImmediateProgress(Action<(long,long,string)> action): IProgress<(long,long,string)> {public void Report((long,long,string) value)=>action(value);}
