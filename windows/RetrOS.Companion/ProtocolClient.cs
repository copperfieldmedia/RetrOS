using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace RetrOS.Companion;

public record Device(string Name, string Address, int Port, string Fingerprint)
{
    public string Label => $"{Name} · {Address}";
    public string Identity => string.Join(" ", Fingerprint[..16].ToUpperInvariant().Chunk(4).Select(x => new string(x)));
}
public record ReceiverStatus(bool Inventory,string Session,ConsolePalette? Theme=null);
public record SendResult(long Length,bool Uploaded);
public record PairRecord(string Fingerprint, string Token, string Name);

public static class PairStore
{
    private static readonly string DirectoryPath=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"RetrOS Companion");
    public static PairRecord? Load(string fingerprint)
    {
        try {return JsonSerializer.Deserialize<PairRecord>(ProtectedData.Unprotect(File.ReadAllBytes(Path.Combine(DirectoryPath,fingerprint+".pair")),null,DataProtectionScope.CurrentUser));}
        catch {return null;}
    }
    public static void Save(PairRecord pair)
    {
        Directory.CreateDirectory(DirectoryPath);
        var file=Path.Combine(DirectoryPath,pair.Fingerprint+".pair");
        File.WriteAllBytes(file+".tmp",ProtectedData.Protect(JsonSerializer.SerializeToUtf8Bytes(pair),null,DataProtectionScope.CurrentUser));
        File.Move(file+".tmp",file,true);
    }
    public static void Forget(string fingerprint) {File.Delete(Path.Combine(DirectoryPath,fingerprint+".pair"));}
}

public static class Discovery
{
    public const int Port=43821;
    public static async Task<List<Device>> Find(CancellationToken cancellation)
    {
        using var udp=new UdpClient(new IPEndPoint(IPAddress.Any,0));udp.EnableBroadcast=true;
        var nonce=Convert.ToHexString(RandomNumberGenerator.GetBytes(8)).ToLowerInvariant();
        var bytes=Encoding.ASCII.GetBytes("RETROS_DISCOVER_1 "+nonce);
        var addresses=new HashSet<IPAddress>{IPAddress.Broadcast};
        foreach(var nic in NetworkInterface.GetAllNetworkInterfaces().Where(n=>n.OperationalStatus==OperationalStatus.Up))
        foreach(var address in nic.GetIPProperties().UnicastAddresses.Where(a=>a.Address.AddressFamily==AddressFamily.InterNetwork))
        {
            var ip=address.Address.GetAddressBytes();var mask=address.IPv4Mask.GetAddressBytes();
            if(ip[0]==127) continue;
            addresses.Add(new IPAddress(ip.Zip(mask,(a,b)=>(byte)(a | ~b)).ToArray()));
        }
        foreach(var address in addresses) {try {await udp.SendAsync(bytes,new IPEndPoint(address,Port),cancellation);} catch(SocketException) {}}
        var found=new Dictionary<string,Device>();
        using var timeout=CancellationTokenSource.CreateLinkedTokenSource(cancellation);timeout.CancelAfter(1800);
        while(!timeout.IsCancellationRequested)
        {
            try {
                var packet=await udp.ReceiveAsync(timeout.Token);
                if(packet.Buffer.Length>2048) continue;
                using var json=JsonDocument.Parse(packet.Buffer);var root=json.RootElement;
                var fingerprint=root.GetProperty("fingerprint").GetString() ?? "";
                if(root.GetProperty("protocol").GetInt32()!=1 || root.GetProperty("nonce").GetString()!=nonce || !ValidFingerprint(fingerprint))continue;
                var port=root.GetProperty("port").GetInt32();if(port!=43822)continue;
                var name=(root.GetProperty("name").GetString() ?? "Android RetrOS");
                found[fingerprint]=new Device(name[..Math.Min(name.Length,80)],packet.RemoteEndPoint.Address.ToString(),port,fingerprint);
            } catch(OperationCanceledException) {break;} catch(Exception e) when(e is JsonException or KeyNotFoundException or InvalidOperationException or FormatException or OverflowException) {} catch(SocketException) {break;}
        }
        return found.Values.ToList();
    }
    public static bool ValidFingerprint(string value)=>value.Length==64 && value.All(c=>c is >= '0' and <= '9' or >= 'a' and <= 'f');
    public static async Task<Device> Probe(string address,int port,CancellationToken cancellation)
    {
        if(!IPAddress.TryParse(address,out var ip) || ip.AddressFamily!=AddressFamily.InterNetwork)throw new InvalidOperationException("Enter the IPv4 address shown on Android.");
        using var tcp=new TcpClient();await tcp.ConnectAsync(ip,port,cancellation);
        string fingerprint="";
        using var ssl=new System.Net.Security.SslStream(tcp.GetStream(),false,(_,certificate,_,_)=>{if(certificate==null)return false;fingerprint=Convert.ToHexString(SHA256.HashData(certificate.GetRawCertData())).ToLowerInvariant();return true;});
        // This probe sends no credentials or files. Pairing requires comparing the public identity.
        await ssl.AuthenticateAsClientAsync(new System.Net.Security.SslClientAuthenticationOptions{TargetHost=address},cancellation);
        return new Device("Android RetrOS",address,port,fingerprint);
    }
}

public sealed class ProtocolClient : IDisposable
{
    private readonly HttpClient http;
    public ProtocolClient(Device device,string? token=null)
    {
        if(!Discovery.ValidFingerprint(device.Fingerprint))throw new InvalidOperationException("Invalid device identity.");
        var handler=new HttpClientHandler{AllowAutoRedirect=false,UseProxy=false};
        handler.ServerCertificateCustomValidationCallback=(_,certificate,_,_)=>certificate!=null && CryptographicOperations.FixedTimeEquals(SHA256.HashData(certificate.RawData),Convert.FromHexString(device.Fingerprint));
        http=new HttpClient(handler){BaseAddress=new Uri($"https://{device.Address}:{device.Port}"),Timeout=Timeout.InfiniteTimeSpan};
        if(token!=null)http.DefaultRequestHeaders.Authorization=new("Bearer",token);
        http.DefaultRequestHeaders.ExpectContinue=false;
    }
    public async Task<string> Pair(string code,CancellationToken cancellation)
    {
        using var content=new StringContent(JsonSerializer.Serialize(new {code}),Encoding.UTF8,"application/json");
        using var response=await http.PostAsync("/v1/pair",content,cancellation);var json=await Result(response,cancellation);
        var token=json.GetProperty("token").GetString() ?? "";
        if(token.Length!=64)throw new InvalidDataException("Unexpected pairing response.");return token;
    }
    public async Task<ReceiverStatus> Check(CancellationToken cancellation) {using var response=await http.GetAsync("/v1/status",cancellation);var result=await Result(response,cancellation);return new(result.TryGetProperty("inventory",out var supported) && supported.GetInt32()==1,result.TryGetProperty("librarySession",out var session)?session.GetString() ?? "":"",result.TryGetProperty("theme",out var theme)?ConsolePalette.Parse(theme):null);}
    public async Task Scan(CancellationToken cancellation) {using var content=new ByteArrayContent([]);using var response=await http.PostAsync("/v1/scan",content,cancellation);await Result(response,cancellation);}
    public async Task<JsonElement> Console(string operation,object body,CancellationToken cancellation)
    {
        if(!operation.All(c=>char.IsAsciiLetterOrDigit(c) || c=='/'))throw new ArgumentException("Invalid console operation.");
        var bytes=JsonSerializer.SerializeToUtf8Bytes(body);
        if(bytes.Length>65536)throw new InvalidOperationException("Console request is too large.");
        try {
            using var content=new ByteArrayContent(bytes);content.Headers.ContentType=new("application/json");
            using var response=await http.PostAsync("/v1/console/"+operation,content,cancellation);
            return await Result(response,cancellation,524288);
        }finally {CryptographicOperations.ZeroMemory(bytes);}
    }
    public async Task<PhoneSnapshot> Library(CancellationToken cancellation)
    {
        var files=new List<PhoneFile>();var paths=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        string? snapshot=null;string session="";long created=0;int total=-1,offset=0;
        do {
            using var request=new HttpRequestMessage(HttpMethod.Post,"/v1/library"){Content=new ByteArrayContent([])};
            request.Headers.Add("X-RetrOS-Offset",offset.ToString(global::System.Globalization.CultureInfo.InvariantCulture));
            if(snapshot!=null)request.Headers.Add("X-RetrOS-Snapshot",snapshot);
            using var response=await http.SendAsync(request,HttpCompletionOption.ResponseHeadersRead,cancellation);
            var page=await Result(response,cancellation,262144);
            var id=page.GetProperty("snapshot").GetString();var pageSession=page.GetProperty("session").GetString() ?? "";var stamp=page.GetProperty("created").GetInt64();var count=page.GetProperty("total").GetInt32();
            if(pageSession.Length is <1 or >100 || !Guid.TryParse(id,out _) || count is <0 or >50000 || page.GetProperty("offset").GetInt32()!=offset
                || (snapshot!=null && (id!=snapshot || pageSession!=session || stamp!=created || count!=total)))throw new InvalidDataException("Phone list changed during refresh.");
            snapshot=id;session=pageSession;created=stamp;total=count;
            var entries=page.GetProperty("files").EnumerateArray().ToArray();
            if(entries.Length>128 || offset+entries.Length>total)throw new InvalidDataException("Invalid phone list page.");
            foreach(var entry in entries) {
                var path=entry.GetProperty("path").GetString() ?? "";var size=entry.GetProperty("size").GetInt64();
                if(!QueueIndexer.ValidPath(path) || size<0 || !paths.Add(path))throw new InvalidDataException("Invalid or ambiguous phone filename.");
                files.Add(new(path,size));
            }
            var next=page.GetProperty("next").GetInt32();
            if(next==-1){if(files.Count!=total)throw new InvalidDataException("Incomplete phone list.");break;}
            if(entries.Length!=128 || next!=offset+entries.Length || next>=total)throw new InvalidDataException("Invalid phone list continuation.");
            offset=next;
        }while(true);
        return new(DateTimeOffset.FromUnixTimeMilliseconds(created),files,session);
    }
    public async Task<SendResult> Send(string source,string relative,IProgress<(long,long,string)> progress,CancellationToken cancellation)
    {
        await using var input=new FileStream(source,FileMode.Open,FileAccess.Read,FileShare.Read,256*1024,FileOptions.Asynchronous|FileOptions.SequentialScan);
        if(input.Length>64L*1024*1024*1024)throw new InvalidOperationException("Files larger than 64 GB are not supported.");
        progress.Report((0,input.Length,"Checking source"));
        var hash=Convert.ToHexString(await SHA256.HashDataAsync(input,cancellation)).ToLowerInvariant();input.Position=0;
        progress.Report((0,input.Length,"Checking phone"));
        var encodedPath=Convert.ToBase64String(Encoding.UTF8.GetBytes(relative)).TrimEnd('=').Replace('+','-').Replace('/','_');
        using(var check=new HttpRequestMessage(HttpMethod.Post,"/v1/check")) {
            check.Headers.Add("X-RetrOS-Path",encodedPath);check.Headers.Add("X-RetrOS-SHA256",hash);check.Content=new ByteArrayContent([]);
            using var existing=await http.SendAsync(check,cancellation);var status=await Result(existing,cancellation);
            if(status.GetProperty("exists").GetBoolean()) {if(status.GetProperty("matches").GetBoolean())return new(input.Length,false);throw new InvalidOperationException("A different file exists at this destination. Existing file preserved.");}
        }
        using var request=new HttpRequestMessage(HttpMethod.Put,"/v1/file");
        request.Headers.Add("X-RetrOS-Path",encodedPath);
        request.Headers.Add("X-RetrOS-SHA256",hash);
        request.Content=new ProgressContent(input,progress);
        using var response=await http.SendAsync(request,HttpCompletionOption.ResponseHeadersRead,cancellation);
        var result=await Result(response,cancellation);
        if(result.GetProperty("sha256").GetString()!=hash)throw new InvalidDataException("The phone returned a different checksum.");
        return new(input.Length,true);
    }
    private static async Task<JsonElement> Result(HttpResponseMessage response,CancellationToken cancellation,int maximum=32768)
    {
        if(response.Content.Headers.ContentLength>maximum)throw new InvalidDataException("Response too large.");
        await using var stream=await response.Content.ReadAsStreamAsync(cancellation);
        using var memory=new MemoryStream();var buffer=new byte[4096];
        int read;while((read=await stream.ReadAsync(buffer,cancellation))>0){if(memory.Length+read>maximum)throw new InvalidDataException("Response too large.");memory.Write(buffer,0,read);}
        using var json=JsonDocument.Parse(memory.ToArray());
        if(!response.IsSuccessStatusCode)throw new InvalidOperationException(json.RootElement.TryGetProperty("message",out var message)?message.GetString():"Android rejected the request.");
        return json.RootElement.Clone();
    }
    public async Task<string> BackupAsync(string kind, string path, bool restore, CancellationToken cancellation)
    {
        if (kind is not ("scrapes" or "states")) throw new ArgumentException("Unknown backup type.");
        using var request = new HttpRequestMessage(restore ? HttpMethod.Put : HttpMethod.Get, "/v1/backup/" + kind);
        if (restore) request.Content = new StreamContent(File.OpenRead(path));
        using var response = await http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, cancellation);
        if (!response.IsSuccessStatusCode) throw new InvalidOperationException("The console could not complete the backup. Check storage access and free space.");
        if (restore) {
            using var json=JsonDocument.Parse(await response.Content.ReadAsStringAsync(cancellation));
            return json.RootElement.GetProperty("message").GetString() ?? "Restored.";
        }
        var temp=path+"."+Guid.NewGuid().ToString("N")+".partial";
        try {
            await using (var output=new FileStream(temp,FileMode.CreateNew,FileAccess.Write,FileShare.None,65536,true)) {
                await response.Content.CopyToAsync(output,cancellation);
                if (response.Content.Headers.ContentLength is long size && output.Length!=size) throw new IOException("Incomplete backup.");
            }
            File.Move(temp,path,true);return "Backup saved to "+path;
        } finally {if(File.Exists(temp))File.Delete(temp);}
    }
    public void Dispose()=>http.Dispose();
    private sealed class ProgressContent(FileStream stream,IProgress<(long,long,string)> progress): HttpContent
    {
        protected override bool TryComputeLength(out long length){length=stream.Length;return true;}
        protected override Task SerializeToStreamAsync(Stream output,TransportContext? context)=>Copy(output,CancellationToken.None);
        protected override Task SerializeToStreamAsync(Stream output,TransportContext? context,CancellationToken cancellation)=>Copy(output,cancellation);
        private async Task Copy(Stream output,CancellationToken cancellation){
            var buffer=new byte[256*1024];long sent=0;var last=System.Diagnostics.Stopwatch.GetTimestamp();int read;
            progress.Report((0,stream.Length,"Sending"));
            while((read=await stream.ReadAsync(buffer,cancellation))>0){
                await output.WriteAsync(buffer.AsMemory(0,read),cancellation);sent+=read;
                if(System.Diagnostics.Stopwatch.GetElapsedTime(last).TotalMilliseconds>=100 || sent==stream.Length) {
                    progress.Report((sent,stream.Length,"Sending"));last=System.Diagnostics.Stopwatch.GetTimestamp();
                }
            }
            progress.Report((sent,stream.Length,"Verifying"));
        }
    }
}
