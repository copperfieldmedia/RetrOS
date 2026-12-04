using System.IO;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text.Json;
using RetrOS.Companion;

static class InventoryLiveChecks
{
    public static async Task Run(Device device,string token,JsonElement configuration,CancellationToken cancellation)
    {
        using(var anonymous=new ProtocolClient(device)) {
            bool denied=false;try{await anonymous.Library(cancellation);}catch(InvalidOperationException){denied=true;}
            Check(denied,"unpaired library enumeration rejected");
        }
        using var client=new ProtocolClient(device,token);
        var snapshot=await client.Library(cancellation);
        var expected=JsonSerializer.Deserialize<PhoneFile[]>(await File.ReadAllTextAsync(configuration.GetProperty("expectedInventory").GetString()!,cancellation))!;
        Check(snapshot.Files.Count>128 && snapshot.Files.OrderBy(f=>f.Path,StringComparer.Ordinal).SequenceEqual(expected.OrderBy(f=>f.Path,StringComparer.Ordinal)),"all paginated phone paths and sizes match independent ADB enumeration");
        await File.WriteAllTextAsync(configuration.GetProperty("inventoryOutput").GetString()!,JsonSerializer.Serialize(snapshot),cancellation);
        var handler=new HttpClientHandler {UseProxy=false,AllowAutoRedirect=false,ServerCertificateCustomValidationCallback=(_,cert,_,_)=>cert!=null && CryptographicOperations.FixedTimeEquals(SHA256.HashData(cert.RawData),Convert.FromHexString(device.Fingerprint))};
        using var http=new HttpClient(handler){BaseAddress=new Uri($"https://{device.Address}:{device.Port}")};http.DefaultRequestHeaders.Authorization=new("Bearer",token);
        async Task<(int,JsonElement)> Page(string? id,int offset) {
            using var request=new HttpRequestMessage(HttpMethod.Post,"/v1/library"){Content=new ByteArrayContent([])};
            request.Headers.Add("X-RetrOS-Offset",offset.ToString());if(id!=null)request.Headers.Add("X-RetrOS-Snapshot",id);
            using var response=await http.SendAsync(request,HttpCompletionOption.ResponseHeadersRead,cancellation);
            using var document=JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(cancellation));return ((int)response.StatusCode,document.RootElement.Clone());
        }
        Check((await Page(Guid.NewGuid().ToString(),128)).Item1==409,"unknown inventory cursor rejected");
        Check((await Page(null,-1)).Item1==400,"invalid inventory offset rejected");
        var first=await Page(null,0);var id=first.Item2.GetProperty("snapshot").GetString();
        var second=await Page(null,0);
        Check((await Page(id,128)).Item1==409,"replaced snapshot cannot be mixed into a new list");
        id=second.Item2.GetProperty("snapshot").GetString();
        var source=configuration.GetProperty("inventoryFixture").GetString()!;var destination="unsorted/RetrOS inventory check 20261113.dat";
        await client.Send(source,destination,new Progress<(long,long,string)>(),cancellation);
        Check((await Page(id,128)).Item1==409,"completed transfer invalidates older inventory pages");
        var updated=await client.Library(cancellation);
        Check(updated.Files.Count==expected.Length+1 && updated.Files.Any(f=>f.Path==destination && f.Size==new FileInfo(source).Length),"refresh includes the newly transferred file");
        var changed=Path.GetTempFileName();
        try {
            var bytes=await File.ReadAllBytesAsync(source,cancellation);bytes[0]^=255;await File.WriteAllBytesAsync(changed,bytes,cancellation);
            bool conflict=false;try{await client.Send(changed,destination,new Progress<(long,long,string)>(),cancellation);}catch(InvalidOperationException){conflict=true;}
            Check(conflict,"same-size different content is still checksum checked and never overwritten");
        } finally {File.Delete(changed);}
        Console.WriteLine($"INFO verified {expected.Length} existing phone files across {snapshot.Files.Select(f=>f.Folder).Distinct().Count()} populated folders");
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
