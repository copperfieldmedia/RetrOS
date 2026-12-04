using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media.Imaging;

namespace RetrOS.Companion;

public sealed record RemoteArtwork(string Token,string Title,string System,bool HasArtwork,string Provider);
public partial class ArtworkSearchWindow : Window
{
    private readonly RemoteGame game;
    private readonly ProtocolClient client;
    private readonly CancellationTokenSource lifetime;
    private CancellationTokenSource? previewStop;
    private bool busy;
    public bool Applied {get;private set;}
    public ArtworkSearchWindow(RemoteGame game,ProtocolClient client,CancellationToken cancellation)
    {
        InitializeComponent();this.game=game;this.client=client;lifetime=CancellationTokenSource.CreateLinkedTokenSource(cancellation);
        GameLabel.Text=game.Title;Query.Text=game.Title;
        Provider.ItemsSource=new[]{new RemoteSystem("screenscraper","ScreenScraper"),new RemoteSystem("thegamesdb","TheGamesDB"),new RemoteSystem("steamgriddb","SteamGridDB")};Provider.SelectedIndex=0;
        Closed+=(_,_)=>{lifetime.Cancel();previewStop?.Cancel();};
    }
    private async Task Run(Func<Task> action)
    {
        if(busy)return;busy=true;SearchButton.IsEnabled=false;ApplyButton.IsEnabled=false;ImagesButton.IsEnabled=false;Matches.IsEnabled=false;
        try {await action();}
        catch(OperationCanceledException){}
        catch(Exception error){Status.Text=error is InvalidOperationException or InvalidDataException or ArgumentException ? error.Message : "Artwork request failed. Check provider access and connection.";}
        finally {busy=false;SearchButton.IsEnabled=true;Matches.IsEnabled=true;UpdateButtons();}
    }
    private void UpdateButtons(){var match=Matches.SelectedItem as RemoteArtwork;ApplyButton.IsEnabled=!busy && match?.HasArtwork==true;ImagesButton.IsEnabled=!busy && match is {Provider:"steamgriddb",HasArtwork:false};}
    private void ShowMatches(JsonElement result)
    {
        Matches.ItemsSource=result.GetProperty("matches").EnumerateArray().Select(m=>new RemoteArtwork(m.GetProperty("token").GetString()!,m.GetProperty("title").GetString()!,m.GetProperty("system").GetString()!,m.GetProperty("hasArtwork").GetBoolean(),m.GetProperty("provider").GetString()!)).ToArray();
        Status.Text=Matches.Items.Count==0?"No matches. Try a shorter title or another provider.":$"{Matches.Items.Count} matches. Choose one to preview.";Preview.Source=null;
    }
    private async void Search(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        previewStop?.Cancel();ShowMatches(await client.Console("scrape/search",new{id=game.Id,provider=Provider.SelectedValue as string,query=Query.Text},lifetime.Token));
    });
    private async void Images(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(Matches.SelectedItem is RemoteArtwork match)ShowMatches(await client.Console("scrape/images",new{token=match.Token},lifetime.Token));
    });
    private async void SelectionChanged(object sender,SelectionChangedEventArgs e)
    {
        previewStop?.Cancel();UpdateButtons();Preview.Source=null;if(Matches.SelectedItem is not RemoteArtwork {HasArtwork:true} match)return;
        previewStop=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);var stop=previewStop.Token;
        try {
            await Task.Delay(180,stop);var result=await client.Console("scrape/preview",new{token=match.Token},stop);
            if(result.GetProperty("mime").GetString()!="image/jpeg")throw new InvalidDataException("Unsupported preview.");
            var bytes=Convert.FromBase64String(result.GetProperty("data").GetString()!);if(bytes.Length>262144)throw new InvalidDataException("Preview too large.");
            using var input=new MemoryStream(bytes);var image=new BitmapImage();image.BeginInit();image.CacheOption=BitmapCacheOption.OnLoad;image.DecodePixelWidth=320;image.StreamSource=input;image.EndInit();image.Freeze();
            if(!stop.IsCancellationRequested && Equals(Matches.SelectedItem,match))Preview.Source=image;
        }catch(OperationCanceledException){}catch(Exception){if(!stop.IsCancellationRequested)Status.Text="Preview unavailable. Try another cover.";}
    }
    private async void Apply(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(Matches.SelectedItem is not RemoteArtwork match)return;
        await client.Console("scrape/apply",new{token=match.Token},lifetime.Token);Applied=true;DialogResult=true;
    });
}
