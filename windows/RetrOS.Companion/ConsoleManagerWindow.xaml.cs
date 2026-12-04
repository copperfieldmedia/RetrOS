using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;

namespace RetrOS.Companion;

public sealed record RemoteSystem(string Id,string Name);
public sealed record RemoteGame(string Id,string Title,string System,string SystemName,string Path,string Source,long Size,bool Favourite,string Playtime,int PlayCount,string Artwork,bool CanDelete)
{
    public string ShortPlaytime=>Playtime=="Not tracked yet"?"—":Playtime;
}
public sealed record RemoteAccount(string Id,string Name,string Detail,string Url,JsonElement Fields);
public sealed record RemotePreset(string Name,JsonObject Studio);

public partial class ConsoleManagerWindow : Window
{
    private readonly ProtocolClient client;
    private readonly CancellationTokenSource lifetime=new();
    private readonly SemaphoreSlim coverRequests=new(2,2);
    private readonly Dictionary<string,BitmapImage> covers=[];
    private readonly ObservableCollection<RemoteGame> games=[];
    private readonly Dictionary<string,Control> accountInputs=[];
    private readonly DispatcherTimer polling=new(){Interval=TimeSpan.FromSeconds(3)};
    private JsonObject? theme;
    private string revision="";
    private bool busy,loadingTheme,pollingNow;
    private RemoteGame? selectedGame;
    public ConsoleManagerWindow(Device device,string token)
    {
        InitializeComponent();DeviceLabel.Text=device.Label;client=new(device,token);GameList.ItemsSource=games;
        BackgroundStyle.ItemsSource=new[]{"studio","gaming","aurora","nebula","prism","stars","static"};
        Motion.ItemsSource=new[]{"drift","diagonal","rise","orbit","bounce","static"};
        ColourMode.ItemsSource=new[]{"theme","classic","custom","cycle"};Quality.ItemsSource=new[]{"battery","balanced","high"};
        BackgroundStyle.SelectionChanged+=(_,_)=>UpdateStudioControls();ColourMode.SelectionChanged+=(_,_)=>UpdateStudioControls();
        Loaded+=async (_,_)=>await Run(Reload);
        Closed+=(_,_)=>{polling.Stop();lifetime.Cancel();ClearAccountInputs();client.Dispose();};
        polling.Tick+=async (_,_)=>{
            if(busy || pollingNow || Tabs.SelectedIndex!=2)return;
            pollingNow=true;try {await RefreshScrape();}catch(OperationCanceledException){}catch(Exception){Status.Text="Console connection interrupted. Refresh to reconnect.";}finally {pollingNow=false;}
        };
        polling.Start();
    }
    private Task<JsonElement> Call(string operation,object? data=null)=>client.Console(operation,data ?? new{},lifetime.Token);
    private async Task Run(Func<Task> action)
    {
        if(busy)return;busy=true;Tabs.IsEnabled=false;
        try {await action();}
        catch(OperationCanceledException){if(!lifetime.IsCancellationRequested)Status.Text="Operation cancelled.";}
        catch(Exception error){Status.Text=error is InvalidOperationException or InvalidDataException or ArgumentException ? error.Message : "Could not reach the console. Check sharing and refresh.";}
        finally {busy=false;if(!lifetime.IsCancellationRequested)Tabs.IsEnabled=true;}
    }
    private async void SaveBackup(object sender,RoutedEventArgs e) {
        var type=(string)((Button)sender).Tag;
        var picker=new Microsoft.Win32.SaveFileDialog {FileName="RetrOS-"+type+".zip",Filter="RetrOS backup (*.zip)|*.zip"};
        if(picker.ShowDialog(this)==true)await Run(async()=>{Status.Text="Preparing backup on console…";Status.Text=await client.BackupAsync(type,picker.FileName,false,lifetime.Token);});
    }
    private async void RestoreBackup(object sender,RoutedEventArgs e) {
        var type=(string)((Button)sender).Tag;
        var picker=new Microsoft.Win32.OpenFileDialog {Filter="RetrOS backup (*.zip)|*.zip"};
        if(picker.ShowDialog(this)==true)await Run(async()=>{Status.Text="Restoring backup on console…";Status.Text=await client.BackupAsync(type,picker.FileName,true,lifetime.Token);});
    }
    private async void ReloadClicked(object sender,RoutedEventArgs e)=>await Run(Reload);
    private async Task Reload()
    {
        Status.Text="Reading console settings and library…";
        await LoadSettings();await LoadAccounts();await LoadGames();await RefreshScrape();Status.Text=$"{games.Count:N0} games on this console.";
    }
    private async Task LoadGames()
    {
        var items=new List<RemoteGame>();var ids=new HashSet<string>();string? snapshot=null;int offset=0,total=-1;
        do {
            var page=await Call("games",new{offset,snapshot=snapshot ?? ""});
            var id=page.GetProperty("snapshot").GetString();var count=page.GetProperty("total").GetInt32();
            if(!Guid.TryParse(id,out _) || count is <0 or >100000 || page.GetProperty("offset").GetInt32()!=offset || (snapshot!=null && (snapshot!=id || total!=count)))throw new InvalidDataException("Console library changed during refresh.");
            snapshot=id;total=count;var entries=page.GetProperty("games").EnumerateArray().ToArray();
            if(entries.Length>100 || items.Count+entries.Length>total)throw new InvalidDataException("Invalid console library page.");
            foreach(var g in entries) {
                var game=new RemoteGame(g.GetProperty("id").GetString()!,g.GetProperty("title").GetString()!,g.GetProperty("system").GetString()!,g.GetProperty("systemName").GetString()!,g.GetProperty("path").GetString()!,g.GetProperty("source").GetString()!,g.GetProperty("size").GetInt64(),g.GetProperty("favourite").GetBoolean(),g.GetProperty("playtime").GetString()!,g.GetProperty("playCount").GetInt32(),g.GetProperty("artwork").GetString()!,g.GetProperty("canDelete").GetBoolean());
                if(!ids.Add(game.Id) || game.Id.Length>512 || game.Title.Length>4096 || game.Artwork.Length is not (0 or 64))throw new InvalidDataException("Invalid console game entry.");items.Add(game);
            }
            var next=page.GetProperty("next").GetInt32();if(next==-1){if(items.Count!=total)throw new InvalidDataException("Incomplete console library.");break;}
            if(entries.Length!=100 || next!=offset+entries.Length || next>=total)throw new InvalidDataException("Invalid console continuation.");offset=next;
        }while(true);
        var old=selectedGame?.Id;games.Clear();foreach(var game in items)games.Add(game);
        GameSystem.ItemsSource=new[]{"All systems"}.Concat(games.Select(g=>g.SystemName).Distinct().Order()).ToArray();GameSystem.SelectedIndex=0;
        FilterGames(null!,null!);GameList.SelectedItem=games.FirstOrDefault(g=>g.Id==old) ?? games.FirstOrDefault();
    }
    private void FilterGames(object sender,RoutedEventArgs e)
    {
        if(GameList==null)return;var query=GameSearch.Text.Trim();var system=GameSystem.SelectedItem as string;
        var view=CollectionViewSource.GetDefaultView(games);view.Filter=item=>item is RemoteGame g && (string.IsNullOrEmpty(system) || system=="All systems" || g.SystemName==system)
            && (query.Length==0 || g.Title.Contains(query,StringComparison.OrdinalIgnoreCase) || g.Path.Contains(query,StringComparison.OrdinalIgnoreCase));
    }
    private static BitmapImage DecodeImage(JsonElement json)
    {
        if(json.GetProperty("mime").GetString()!="image/jpeg")throw new InvalidDataException("Unsupported artwork.");
        var bytes=Convert.FromBase64String(json.GetProperty("data").GetString()!);if(bytes.Length>262144)throw new InvalidDataException("Artwork too large.");
        using var stream=new MemoryStream(bytes);var image=new BitmapImage();image.BeginInit();image.CacheOption=BitmapCacheOption.OnLoad;image.DecodePixelWidth=320;image.StreamSource=stream;image.EndInit();image.Freeze();return image;
    }
    private async Task<BitmapImage?> Cover(RemoteGame game)
    {
        if(game.Artwork.Length==0)return null;var key=game.Id+":"+game.Artwork;
        if(covers.TryGetValue(key,out var cached))return cached;
        await coverRequests.WaitAsync(lifetime.Token);
        try {
            if(covers.TryGetValue(key,out cached))return cached;
            var image=DecodeImage(await Call("artwork",new{id=game.Id,key=game.Artwork}));
            while(covers.Count>=160)covers.Remove(covers.Keys.First());covers[key]=image;return image;
        }finally {coverRequests.Release();}
    }
    private async void CoverLoaded(object sender,RoutedEventArgs e)
    {
        if(sender is not Image image || image.DataContext is not RemoteGame game)return;image.Source=null;
        try {var cover=await Cover(game);if(ReferenceEquals(image.DataContext,game))image.Source=cover;}catch(Exception){/* A missing cover never hides the game. */}
    }
    private void CoverChanged(object sender,DependencyPropertyChangedEventArgs e)=>CoverLoaded(sender,new RoutedEventArgs());
    private async void GameSelected(object sender,SelectionChangedEventArgs e)
    {
        selectedGame=GameList.SelectedItem as RemoteGame;var game=selectedGame;GameDetails.IsEnabled=game!=null;DetailCover.Source=null;
        GameDetailsScroll.Visibility=game==null?Visibility.Collapsed:Visibility.Visible;EmptyGame.Visibility=game==null?Visibility.Visible:Visibility.Collapsed;if(game==null)return;
        DetailFallback.Text=game.SystemName;DetailFallback.Visibility=Visibility.Visible;
        GameTitle.Text=game.Title;Favourite.IsChecked=game.Favourite;EditSystem.SelectedValue=game.System;
        GameInfo.Text=$"{game.Playtime} · {game.PlayCount} launches";GamePath.Text=$"{game.Source}\n{game.Path}";DeleteButton.IsEnabled=game.CanDelete;
        try {var cover=await Cover(game);if(selectedGame==game){DetailCover.Source=cover;DetailFallback.Visibility=cover==null?Visibility.Visible:Visibility.Collapsed;}}catch(Exception){}
    }
    private async void SaveGame(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(selectedGame==null)return;
        await Call("game/update",new{id=selectedGame.Id,title=GameTitle.Text,system=EditSystem.SelectedValue as string ?? selectedGame.System,favourite=Favourite.IsChecked==true});await LoadGames();Status.Text="Game details saved.";
    });
    private async void DeleteGames(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        var selected=GameList.SelectedItems.Cast<RemoteGame>().Where(g=>g.CanDelete).ToArray();if(selected.Length==0)return;
        var plan=await Call("delete/plan",new{ids=selected.Select(g=>g.Id).ToArray()});var paths=plan.GetProperty("files").EnumerateArray().Select(f=>f.GetString()!).ToArray();
        var size=plan.GetProperty("bytes").GetInt64()/1048576d;
        if(!Confirm("Delete ROM files?",$"Permanently delete {paths.Length} files ({size:N1} MB) from their source?\nThis cannot be undone. Saves, artwork and history are kept.\n\n{string.Join('\n',paths)}","Delete files"))return;
        var result=await Call("delete/commit",new{token=plan.GetProperty("token").GetString(),confirmed=true});await LoadGames();Status.Text=$"Deleted {result.GetProperty("deleted").GetInt32()} ROM files.";
    });
    private bool Confirm(string title,string message,string action)
    {
        var window=Dialog(title,600,480);var layout=new Grid{Margin=new(22)};layout.RowDefinitions.Add(new());layout.RowDefinitions.Add(new(){Height=GridLength.Auto});
        var text=new TextBox{Text=message,IsReadOnly=true,TextWrapping=TextWrapping.Wrap,VerticalScrollBarVisibility=ScrollBarVisibility.Auto,BorderThickness=new(0),Margin=new(0,0,0,18)};
        layout.Children.Add(text);var buttons=new StackPanel{Orientation=Orientation.Horizontal,HorizontalAlignment=HorizontalAlignment.Right};Grid.SetRow(buttons,1);layout.Children.Add(buttons);
        var cancel=new Button{Content="Cancel",IsCancel=true,Margin=new(0,0,10,0)};cancel.Click+=(_,_)=>window.DialogResult=false;
        var accept=new Button{Content=action};accept.Click+=(_,_)=>window.DialogResult=true;buttons.Children.Add(cancel);buttons.Children.Add(accept);window.Content=layout;window.Loaded+=(_,_)=>cancel.Focus();return window.ShowDialog()==true;
    }
    private Window Dialog(string title,int width,int height)
    {
        var window=new Window{Owner=this,Title=title,Width=width,Height=height,MinWidth=width,MinHeight=height,WindowStartupLocation=WindowStartupLocation.CenterOwner,FontFamily=FontFamily,FontSize=14,Icon=Icon};
        foreach(var key in Resources.Keys)window.Resources[key]=Resources[key];window.SetResourceReference(BackgroundProperty,"Background");window.SetResourceReference(ForegroundProperty,"Text");return window;
    }
    private async Task LoadAccounts()
    {
        var previous=(AccountChoice.SelectedItem as RemoteAccount)?.Id;var json=await Call("accounts");
        var providers=json.GetProperty("providers").EnumerateArray().Select(p=>new RemoteAccount(p.GetProperty("id").GetString()!,p.GetProperty("name").GetString()!,p.GetProperty("detail").GetString()!,p.GetProperty("url").GetString()!,p.GetProperty("fields").Clone())).ToArray();
        AccountChoice.ItemsSource=providers;AccountChoice.SelectedItem=providers.FirstOrDefault(p=>p.Id==previous) ?? providers.First();
        ScrapeProvider.ItemsSource=providers.Where(p=>p.Id is "screenscraper" or "thegamesdb" or "steamgriddb").ToArray();ScrapeProvider.SelectedIndex=0;
    }
    private void ClearAccountInputs(){foreach(var field in accountInputs.Values)if(field is PasswordBox password)password.Clear();else if(field is TextBox text)text.Clear();accountInputs.Clear();}
    private void AccountSelected(object sender,SelectionChangedEventArgs e)
    {
        ClearAccountInputs();AccountFields.Children.Clear();if(AccountChoice.SelectedItem is not RemoteAccount provider)return;AccountDetail.Text=provider.Detail;
        foreach(var field in provider.Fields.EnumerateArray()) {
            var key=field.GetProperty("key").GetString()!;var label=field.GetProperty("label").GetString()!;var configured=field.GetProperty("configured").GetBoolean();
            AccountFields.Children.Add(new TextBlock{Text=label+(configured?" · saved":""),Margin=new(0,10,0,6)});
            Control control=field.GetProperty("secret").GetBoolean()?new PasswordBox{MaxLength=4096}:new TextBox{MaxLength=4096};
            System.Windows.Automation.AutomationProperties.SetName(control,label);AccountFields.Children.Add(control);accountInputs[key]=control;
        }
    }
    private async void SaveAccount(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(AccountChoice.SelectedItem is not RemoteAccount provider)return;
        var fields=accountInputs.Select(p=>new KeyValuePair<string,string>(p.Key,p.Value is PasswordBox password?password.Password:((TextBox)p.Value).Text)).Where(p=>!string.IsNullOrWhiteSpace(p.Value)).ToDictionary();
        try {Status.Text=(await Call("account/save",new{provider=provider.Id,fields})).GetProperty("message").GetString();}
        finally {fields.Clear();ClearAccountInputs();}
        await LoadAccounts();
    });
    private async void TestAccount(object sender,RoutedEventArgs e)=>await Run(async ()=>{if(AccountChoice.SelectedItem is RemoteAccount provider)Status.Text=(await Call("account/test",new{provider=provider.Id})).GetProperty("message").GetString();});
    private async void ClearAccount(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(AccountChoice.SelectedItem is not RemoteAccount provider || !Confirm("Remove account?",$"Remove the saved {provider.Name} credentials from this console?","Remove account"))return;
        await Call("account/clear",new{provider=provider.Id,confirmed=true});await LoadAccounts();Status.Text="Account removed.";
    });
    private void AccountWebsite(object sender,RoutedEventArgs e)
    {
        if(AccountChoice.SelectedItem is RemoteAccount provider && Uri.TryCreate(provider.Url,UriKind.Absolute,out var url) && url.Scheme=="https" && new[]{"retroachievements.org","www.screenscraper.fr","www.steamgriddb.com","api.thegamesdb.net","steamcommunity.com"}.Contains(url.Host))Process.Start(new ProcessStartInfo(url.AbsoluteUri){UseShellExecute=true});
    }
    private async Task RefreshScrape()
    {
        var value=await Call("scrape/status");ScrapeStatus.Text=$"{value.GetProperty("done").GetInt32()} / {value.GetProperty("total").GetInt32()} · {value.GetProperty("status").GetString()}\n{value.GetProperty("message").GetString()}";
        ScrapeProgress.Maximum=Math.Max(1,value.GetProperty("total").GetInt32());ScrapeProgress.Value=value.GetProperty("done").GetInt32();
        ScrapeResults.ItemsSource=value.GetProperty("results").EnumerateArray().Select(x=>$"{x.GetProperty("title").GetString()} · {x.GetProperty("result").GetString()}").ToArray();
    }
    private async void StartScrape(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        if(ScrapeSystem.SelectedValue is not string system || ScrapeProvider.SelectedValue is not string provider)return;
        await Call("scrape/start",new {system,provider,replace=ReplaceCovers.IsChecked==true,
            media=new {boxes=ScrapeBoxes.IsChecked==true,video=ScrapeVideos.IsChecked==true,manual=ScrapeManuals.IsChecked==true}});await RefreshScrape();Status.Text="Scraping continues on the console if this window is closed.";
    });
    private async void PauseScrape(object sender,RoutedEventArgs e)=>await Run(async ()=>{await Call("scrape/pause");await RefreshScrape();});
    private async void ResumeScrape(object sender,RoutedEventArgs e)=>await Run(async ()=>{await Call("scrape/resume");await RefreshScrape();});
    private async Task LoadSettings()
    {
        var settings=await Call("settings");AdoptSettings(settings);
        var systems=settings.GetProperty("systems").EnumerateArray().Select(s=>new RemoteSystem(s.GetProperty("id").GetString()!,s.GetProperty("name").GetString()!)).ToArray();
        EditSystem.ItemsSource=systems;ScrapeSystem.ItemsSource=systems;ScrapeSystem.SelectedIndex=0;
        Packs.ItemsSource=settings.GetProperty("packs").EnumerateArray().Select(x=>x.GetString()!).ToArray();
        StudioPreset.ItemsSource=settings.GetProperty("presets").EnumerateArray().Select(p=>new RemotePreset(p.GetProperty("name").GetString()!,(JsonObject)JsonNode.Parse(p.GetProperty("studio").GetRawText())!)).ToArray();PopulateTheme();
    }
    private void AdoptSettings(JsonElement settings)
    {
        theme=(JsonObject)JsonNode.Parse(settings.GetProperty("theme").GetRawText())!;revision=settings.GetProperty("revision").GetString()!;
        var palette=ConsolePalette.Parse(settings.GetProperty("palette"));ConsolePalette.Apply(Resources,palette);Scene.SetPalette(palette);
        var values=settings.GetProperty("values");KeepAwake.IsChecked=values.GetProperty("keep_awake").GetString()=="true";AutoReceive.IsChecked=values.GetProperty("transfer_auto").GetString()=="true";PcEnabled.IsChecked=values.GetProperty("pc_enabled").GetString()=="true";
        bool Enabled(string key)=>values.TryGetProperty(key,out var flag) && flag.GetString()=="true";
        ScrapeBoxes.IsChecked=Enabled("scrape_media_boxes");
        ScrapeVideos.IsChecked=Enabled("scrape_media_video");
        ScrapeManuals.IsChecked=Enabled("scrape_media_manual");
        var brightness=values.GetProperty("screen_brightness").GetString();SystemBrightness.IsChecked=string.IsNullOrEmpty(brightness);Brightness.Value=double.TryParse(brightness,CultureInfo.InvariantCulture,out var level)?level:.5;
    }
    private void PopulateTheme()
    {
        if(theme==null)return;loadingTheme=true;
        try {
            AccentColor.Text=theme["accent"]!.GetValue<string>();SecondaryColor.Text=theme["secondary"]!.GetValue<string>();BackgroundStyle.SelectedItem=theme["background"]!.GetValue<string>();
            ReducedMotion.IsChecked=theme["reducedMotion"]!.GetValue<bool>();LowPower.IsChecked=theme["lowPower"]!.GetValue<bool>();var studio=theme["studio"]!;
            Motion.SelectedItem=studio["pattern"]!.GetValue<string>();ColourMode.SelectedItem=studio["colourMode"]!.GetValue<string>();Quality.SelectedItem=studio["quality"]!.GetValue<string>();
            BackdropColor.Text=studio["backgroundColor"]!.GetValue<string>();var palette=studio["palette"]!.AsArray();PaletteOne.Text=palette[0]!.GetValue<string>();PaletteTwo.Text=palette[1]!.GetValue<string>();PaletteThree.Text=palette[2]!.GetValue<string>();
            Density.Value=studio["density"]!.GetValue<double>();Speed.Value=studio["speed"]!.GetValue<double>();IconOpacity.Value=studio["opacity"]!.GetValue<double>();Glow.Value=studio["glow"]!.GetValue<double>();IconSize.Value=studio["sizeMax"]!.GetValue<double>();AvoidContent.IsChecked=studio["avoidContent"]!.GetValue<bool>();
            Packs.SelectedItems.Clear();foreach(var pack in studio["selectedPacks"]!.AsArray())if(Packs.Items.Contains(pack!.GetValue<string>()))Packs.SelectedItems.Add(pack.GetValue<string>());
        }finally {loadingTheme=false;UpdateStudioControls();}
    }
    private void UpdateStudioControls()
    {
        var active=BackgroundStyle.SelectedItem as string=="studio";StudioControls.IsEnabled=active;StudioControls.Opacity=active?1:.45;
        StudioHint.Visibility=active?Visibility.Collapsed:Visibility.Visible;CustomColours.Visibility=ColourMode.SelectedItem as string=="custom"?Visibility.Visible:Visibility.Collapsed;
    }
    private void PresetSelected(object sender,SelectionChangedEventArgs e)
    {
        if(loadingTheme || theme==null || StudioPreset.SelectedItem is not RemotePreset preset)return;theme["studio"]=preset.Studio.DeepClone();theme["background"]="studio";PopulateTheme();
    }
    private JsonObject EditedTheme()
    {
        if(theme==null)throw new InvalidOperationException("Load the console theme first.");var edited=(JsonObject)theme.DeepClone();
        if(new[]{AccentColor,SecondaryColor,BackdropColor,PaletteOne,PaletteTwo,PaletteThree}.Any(field=>!global::System.Text.RegularExpressions.Regex.IsMatch(field.Text,"^#[0-9A-Fa-f]{6}$")))throw new InvalidOperationException("Enter colours as #RRGGBB.");
        edited["accent"]=AccentColor.Text;edited["secondary"]=SecondaryColor.Text;edited["background"]=BackgroundStyle.SelectedItem as string ?? "studio";edited["reducedMotion"]=ReducedMotion.IsChecked==true;edited["lowPower"]=LowPower.IsChecked==true;
        var studio=edited["studio"]!.AsObject();studio["pattern"]=Motion.SelectedItem as string ?? "drift";studio["colourMode"]=ColourMode.SelectedItem as string ?? "theme";studio["quality"]=Quality.SelectedItem as string ?? "balanced";
        studio["backgroundColor"]=BackdropColor.Text;studio["palette"]=new JsonArray(PaletteOne.Text,PaletteTwo.Text,PaletteThree.Text);
        studio["density"]=(int)Density.Value;studio["speed"]=Speed.Value;studio["opacity"]=IconOpacity.Value;studio["glow"]=Glow.Value;studio["sizeMax"]=IconSize.Value;studio["sizeMin"]=Math.Min(studio["sizeMin"]!.GetValue<double>(),IconSize.Value);studio["avoidContent"]=AvoidContent.IsChecked==true;
        studio["selectedPacks"]=new JsonArray(Packs.SelectedItems.Cast<string>().Select(p=>(JsonNode?)JsonValue.Create(p)).ToArray());return edited;
    }
    private async void SaveTheme(object sender,RoutedEventArgs e)=>await Run(async ()=>{AdoptSettings(await Call("theme/save",new{revision,theme=EditedTheme()}));PopulateTheme();Status.Text="Theme applied to the console.";});
    private async void ImportTheme(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        var dialog=new Microsoft.Win32.OpenFileDialog{Filter="RetrOS theme (*.json)|*.json"};if(dialog.ShowDialog(this)!=true)return;
        var file=new FileInfo(dialog.FileName);if(file.Length>32768)throw new InvalidOperationException("Theme files must be 32 KB or smaller.");
        var imported=JsonNode.Parse(await File.ReadAllTextAsync(file.FullName,lifetime.Token));AdoptSettings(await Call("theme/save",new{revision,theme=imported}));PopulateTheme();Status.Text="Imported and applied console theme.";
    });
    private async void ExportTheme(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        var dialog=new Microsoft.Win32.SaveFileDialog{Filter="RetrOS theme (*.json)|*.json",FileName="RetrOS theme.json"};if(dialog.ShowDialog(this)==true){await File.WriteAllTextAsync(dialog.FileName,EditedTheme().ToJsonString(new(){WriteIndented=true}),lifetime.Token);Status.Text="Theme exported.";}
    });
    private async void SaveSettings(object sender,RoutedEventArgs e)=>await Run(async ()=>{
        var values=new Dictionary<string,string>{["keep_awake"]=(KeepAwake.IsChecked==true).ToString().ToLowerInvariant(),["transfer_auto"]=(AutoReceive.IsChecked==true).ToString().ToLowerInvariant(),["pc_enabled"]=(PcEnabled.IsChecked==true).ToString().ToLowerInvariant(),["screen_brightness"]=SystemBrightness.IsChecked==true?"":Brightness.Value.ToString(CultureInfo.InvariantCulture)};
        var draft=theme==null?null:EditedTheme();var draftRevision=revision;
        AdoptSettings(await Call("settings/save",new{values}));
        if(draft!=null){theme=draft;revision=draftRevision;PopulateTheme();}
        Status.Text="Console settings saved.";
    });
    private async void ScanLibrary(object sender,RoutedEventArgs e)=>await Run(async ()=>{await Call("scan");Status.Text="Source scan requested. Refresh the library when the scan finishes.";});
    private async void FindArtwork(object sender,RoutedEventArgs e)
    {
        if(selectedGame==null || busy)return;var game=selectedGame;var dialog=new ArtworkSearchWindow(game,client,lifetime.Token){Owner=this};
        foreach(var key in Resources.Keys)dialog.Resources[key]=Resources[key];dialog.ShowDialog();if(dialog.Applied)await Run(LoadGames);
    }
}
