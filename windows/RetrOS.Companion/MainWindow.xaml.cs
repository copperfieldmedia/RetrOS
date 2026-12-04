using Microsoft.Win32;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.IO;
using System.Net;
using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media.Imaging;

namespace RetrOS.Companion;

public class Observable : INotifyPropertyChanged
{
    public event PropertyChangedEventHandler? PropertyChanged;
    protected void Changed([CallerMemberName] string? name=null)=>PropertyChanged?.Invoke(this,new(name));
    protected void Set<T>(ref T field,T value,[CallerMemberName] string? name=null){field=value;Changed(name);}
}
public class QueueFile(string path,string relative): Observable
{
    public string Path {get;}=path;
    public string RelativePath {get;}=relative;
    public string Title=>System.IO.Path.GetFileName(Path);
    public long Length {get;}=new FileInfo(path).Length;
    public string SizeLabel=>Length<1000000?$"{Length/1000d:F0} KB":$"{Length/1000000d:F1} MB";
    private string presence="Phone list needs refresh";
    public string Presence {get=>presence;set=>Set(ref presence,value);}
    private string status="Queued";
    public string Status {get=>status;set=>Set(ref status,value);}
    private double percent;
    public double Percent {get=>percent;set=>Set(ref percent,value);}
    public bool Done {get;set;}
}
public class CompanionModel: Observable
{
    public TransferMeter Meter {get;}=new();
    public Visibility MeterVisibility=>Meter.Visible?Visibility.Visible:Visibility.Collapsed;
    private string themeStatus="Companion theme";
    public string ThemeStatus {get=>themeStatus;set=>Set(ref themeStatus,value);}
    public PhoneLibrary Phone {get;}=new();
    public ICollectionView PhoneFiles {get;}
    private bool browsing;
    public bool BrowsePhone {get=>browsing;set {Set(ref browsing,value);Changed(nameof(QueuePanelVisibility));Changed(nameof(PhonePanelVisibility));Changed(nameof(QueueSelected));}}
    public bool QueueSelected {get=>!BrowsePhone;set {if(value)BrowsePhone=false;}}
    public Visibility QueuePanelVisibility=>browsing?Visibility.Collapsed:Visibility.Visible;
    public Visibility PhonePanelVisibility=>browsing?Visibility.Visible:Visibility.Collapsed;
    public bool InventorySupported {get;set;}
    public bool CanRefreshPhone=>Connected && InventorySupported && !Phone.IsLoading && !IsSending && !IsPairing;
    private string phoneSearch="";
    public string PhoneSearch {get=>phoneSearch;set {Set(ref phoneSearch,value);RefreshPhoneView();}}
    public Visibility PhoneEmptyVisibility=>PhoneFiles.IsEmpty?Visibility.Visible:Visibility.Collapsed;
    public string PhoneEmptyMessage=>Phone.IsFresh?"No matching files in this folder.":"Refresh to see phone files.";
    public string PhoneSummary=>$"{PhoneFiles.Cast<PhoneFile>().Count()} files · {(Destination.Id.Length==0?"All folders":Destination.Id)}";
    public CompanionModel() {
        Meter.PropertyChanged+=(_,e)=>{if(e.PropertyName==nameof(TransferMeter.Visible))Changed(nameof(MeterVisibility));};
        PhoneFiles=new ListCollectionView(Phone.Files);
        PhoneFiles.Filter=value=>value is PhoneFile file && (Destination.Id.Length==0 || file.Folder.Equals(Destination.Id,StringComparison.OrdinalIgnoreCase))
            && file.Path.Contains(PhoneSearch.Trim(),StringComparison.OrdinalIgnoreCase);
        Phone.PropertyChanged+=(_,e)=>{if(e.PropertyName==nameof(PhoneLibrary.Status)){RefreshPhoneView();Replan();Refresh();}};
    }
    private void RefreshPhoneView(){PhoneFiles.Refresh();Changed(nameof(PhoneSummary));Changed(nameof(PhoneEmptyVisibility));Changed(nameof(PhoneEmptyMessage));}

    public ObservableCollection<Device> Devices {get;}=[];
    // Retain the complete dropped set, including files hidden because they exist on this phone.
    // A different phone/root or a subsequent deletion must make those files eligible again.
    public QueueCollection<QueueFile> Candidates {get;}=[];
    public QueueCollection<QueueFile> Queue {get;}=[];
    public int AlreadyPresent {get;private set;}
    public int DifferentSize {get;private set;}
    public bool HasCandidates=>Candidates.Count>0;
    public string PlanSummary=>!HasCandidates?"":IsSending?$"{AlreadyPresent} existing files skipped and preserved.":!Connected?"Pair or reconnect your console to check which files are missing.":!Phone.IsFresh?"Console file check pending. Existing files will be skipped.":
        $"{Queue.Count} missing · {AlreadyPresent} already on phone"+(DifferentSize>0?$" · {DifferentSize} different size, preserved":"");
    public string EmptyTitle=>!HasCandidates?"Drop your games here":Connected && Phone.IsFresh?"Nothing to transfer":"Checking the phone";
    public string EmptyHint=>!HasCandidates?"Drop a system folder to add missing files. Disc subfolders stay together.":
        Connected && Phone.IsFresh?"Your selection is already on the phone. Send missing rechecks it.":
        "Your selection is kept. A complete phone check is needed before sending.";
    public void Replan()
    {
        if(IsIndexing || IsSending)return;
        var present=Connected && Phone.IsFresh ? Phone.Files.ToDictionary(f=>f.Path,StringComparer.OrdinalIgnoreCase) : null;
        var missing=new List<QueueFile>();AlreadyPresent=0;DifferentSize=0;
        foreach(var file in Candidates) {
            if(file.Done){file.Done=false;file.Percent=0;file.Status="Queued";}
            if(present!=null && present.TryGetValue(file.RelativePath,out var remote)) {
                AlreadyPresent++;if(remote.Size!=file.Length)DifferentSize++;
            } else missing.Add(file);
        }
        Queue.Replace(missing);
        Refresh();
    }
    public void ClearPlan(){Candidates.Clear();Queue.Clear();AlreadyPresent=0;DifferentSize=0;Meter.Reset();Refresh();}
    private Device? selected;
    public Device? SelectedDevice {get=>selected;set {Set(ref selected,value);Phone.SelectDevice(value?.Fingerprint ?? "");Connected=false;Refresh();}}
    private bool sending,connected,indexing,pairing,cancelling;
    public bool IsPairing {get=>pairing;set {Set(ref pairing,value);Refresh();}}
    public bool IsIndexing {get=>indexing;set {Set(ref indexing,value);Refresh();}}
    public bool IsSending {get=>sending;set {Set(ref sending,value);Refresh();}}
    public bool Connected {get=>connected;set {if(connected && !value)Phone.Invalidate("Phone disconnected.");Set(ref connected,value);Refresh();}}
    public bool IsCancelling {get=>cancelling;set {Set(ref cancelling,value);Refresh();}}
    public bool CanEdit=>!sending && !indexing && !pairing;
    public bool CanClear=>CanEdit && HasCandidates;
    public bool CanSend=>connected && !Phone.IsLoading && !sending && !indexing && !pairing && HasCandidates;
    public bool CanCancel=>(sending || indexing) && !cancelling;
    public string CancelLabel=>cancelling?"Cancelling…":"Cancel";
    public bool NeedsPairing=>selected!=null && !connected && !sending && !pairing;
    public bool CanForget=>selected!=null && CanEdit;
    public string DeviceIdentity=>selected?.Identity ?? "Waiting for a console";
    public string ConnectionLabel=>connected?"Console connected":selected!=null?"Console found · not connected":"No console connected";
    public Visibility ConnectedVisibility=>connected?Visibility.Visible:Visibility.Collapsed;
    public Visibility PairingVisibility=>connected?Visibility.Collapsed:Visibility.Visible;
    public Visibility QueueVisibility=>Queue.Count==0?Visibility.Collapsed:Visibility.Visible;
    public string QueueSummary=>$"{Queue.Count} files · {Queue.Sum(x=>x.Length)/1000000d:F1} MB";
    private SystemDestination destination=SystemFolders.Destinations[0];
    public SystemDestination Destination {get=>destination;set {destination=value;Changed(nameof(DestinationLabel));Changed(nameof(DestinationHint));RefreshPhoneView();}}
    public string DestinationLabel=>destination.Id.Length==0?"Automatic destination":$"To /{destination.Id}";
    public string DestinationHint=>destination.Id=="BIOS"?"BIOS files are stored here; emulator setup is separate.":destination.Id.Length==0?"Uses source folders; unclear formats go to unsorted.":"Applies to new files. Queued destinations stay as shown.";
    public Visibility EmptyVisibility=>Queue.Count==0?Visibility.Visible:Visibility.Collapsed;
    private string deviceStatus="Looking on your local network. Enable Transfers in Android RetrOS.",transferStatus="Add games or drop a folder to begin.";
    public string DeviceStatus {get=>deviceStatus;set=>Set(ref deviceStatus,value);}
    public string TransferStatus {get=>transferStatus;set=>Set(ref transferStatus,value);}
    public void Refresh(){foreach(var file in Queue)file.Presence=Phone.Compare(file);foreach(var name in new[]{nameof(PlanSummary),nameof(HasCandidates),nameof(EmptyTitle),nameof(EmptyHint),nameof(CanRefreshPhone),nameof(CanEdit),nameof(CanClear),nameof(QueueVisibility),nameof(PairingVisibility),nameof(CanSend),nameof(CanCancel),nameof(CancelLabel),nameof(NeedsPairing),nameof(CanForget),nameof(DeviceIdentity),nameof(ConnectionLabel),nameof(QueueSummary),nameof(EmptyVisibility),nameof(ConnectedVisibility)})Changed(name);}
}

public partial class MainWindow : Window
{
    public CompanionModel Model {get;}=new();
    public IReadOnlyList<SystemDestination> Destinations=>SystemFolders.Destinations;
    private readonly CancellationTokenSource lifetime=new();
    private CancellationTokenSource? transfer;
    private CancellationTokenSource? indexing;
    private bool searching,connecting;
    private long connectionGeneration;
    private readonly SemaphoreSlim phoneRefreshLock=new(1,1);
    private readonly System.Windows.Threading.DispatcherTimer meterTimer=new(){Interval=TimeSpan.FromMilliseconds(250)};
    private ListBoxItem? dropTarget;
    private string? token;
    private HelpWindow? helpWindow;
    private ConsolePalette? currentPalette;
    private int activePane = 2;
    public MainWindow()
    {
        InitializeComponent();DataContext=Model;DestinationBox.ItemsSource=Destinations;DestinationBox.SelectedIndex=0;
        ApplyTheme(null);meterTimer.Tick+=(_,_)=>Model.Meter.Tick();
        WindowSurface.SizeChanged += (_, _) => ArrangeWorkspace();
        PreviewKeyDown += (_, e) => {
            if (e.Key == System.Windows.Input.Key.F1) { ShowGuide(false); e.Handled = true; }
        };
        Model.PropertyChanged+=(_,e)=>{if(e.PropertyName==nameof(CompanionModel.SelectedDevice)){ApplyTheme(null);if(!Model.IsSending)Model.Meter.Reset();}};
        FolderCount.Text=(Destinations.Count-1).ToString();
        Loaded+=async (_,_)=>{
            var args=Environment.GetCommandLineArgs();var render=Array.IndexOf(args,"--render");
            if(render>=0 && render+1<args.Length){await Task.Delay(200);Render(args[render+1]);Close();return;}
            InitializeTray();
            var setupStep = SetupProgress.Read();
            if (setupStep >= 0) ShowGuide(true, setupStep);
            await DiscoveryLoop();
        };
    }
    private void OpenHelp(object sender,RoutedEventArgs e) => ShowGuide(false);
    private void ShowGuide(bool setup, int? step = null)
    {
        if (helpWindow == null) {
            helpWindow = new HelpWindow(setup, step ?? SetupProgress.Read(), OpenGuideTool) { Owner = this };
            ConsolePalette.Apply(helpWindow.Resources, currentPalette);
            helpWindow.Closed += (_, _) => helpWindow = null;
        }
        helpWindow.Show(); helpWindow.Activate();
    }
    private void ChangePane(object sender, RoutedEventArgs e)
    {
        if (sender is RadioButton { Tag: string tag } && int.TryParse(tag, out var pane)) activePane = pane;
        ArrangeWorkspace();
    }
    private void ArrangeWorkspace()
    {
        if (Workspace == null || ConnectionPane == null || WindowSurface.ActualWidth <= 0) return;
        double width = WindowSurface.ActualWidth;
        bool compact = width < 960;
        CompactTabs.Visibility = compact ? Visibility.Visible : Visibility.Collapsed;
        Shell.Margin = new Thickness(compact ? 14 : 22);
        BrandHeader.Margin = new Thickness(0,0,0,compact ? 8 : 17);
        PrivacyFooter.Visibility = compact ? Visibility.Collapsed : Visibility.Visible;
        TransferPane.Padding = new Thickness(compact ? 12 : 18);
        ViewHeader.Margin = new Thickness(0,0,0,compact ? 8 : 16);
        DestinationBanner.Margin = compact ? new Thickness(0,0,0,8) : new Thickness(0,0,0,14);
        DestinationBanner.Padding = compact ? new Thickness(10,5,10,5) : new Thickness(12,10,12,10);
        DestinationExplanation.Visibility = compact ? Visibility.Collapsed : Visibility.Visible;
        QueueActions.Margin = new Thickness(0,0,0,compact ? 8 : 16);
        QueueStatus.Margin = compact ? new Thickness(0,4,0,6) : new Thickness(0,12,0,14);
        DropArea.Padding = new Thickness(compact ? 8 : 16);
        var columns = Workspace.ColumnDefinitions;
        if (compact) {
            var current = CompactTabs.Children.OfType<RadioButton>().First(tab => Equals(tab.Tag, activePane.ToString()));
            if (current.IsChecked != true) current.IsChecked = true;
            for (int i=0; i<columns.Count; i++) columns[i].Width = i==activePane ? new GridLength(1,GridUnitType.Star) : new GridLength(0);
        } else {
            columns[0].Width=new GridLength(width<1130?180:216); columns[1].Width=new GridLength(14);
            columns[2].Width=new GridLength(1,GridUnitType.Star); columns[3].Width=new GridLength(14);
            columns[4].Width=new GridLength(width<1130?244:278);
        }
        FolderPane.Visibility = !compact || activePane==0 ? Visibility.Visible : Visibility.Collapsed;
        TransferPane.Visibility = !compact || activePane==2 ? Visibility.Visible : Visibility.Collapsed;
        ConnectionPane.Visibility = !compact || activePane==4 ? Visibility.Visible : Visibility.Collapsed;
    }
    private void OpenGuideTool(string tool)
    {
        int pane = tool == "Transfer queue" ? 2 : 4;
        foreach(var item in CompactTabs.Children.OfType<RadioButton>())
            if (Equals(item.Tag,pane.ToString())) item.IsChecked=true;
        Activate();
        if (tool=="Manage console" && Model.Connected) ManageConsole(this,new RoutedEventArgs());
        else if (pane==2) { Model.BrowsePhone=false; TransferPane.MoveFocus(new System.Windows.Input.TraversalRequest(System.Windows.Input.FocusNavigationDirection.First)); }
        else { FindConsoleButton.Focus(); ConnectionPane.ScrollToTop(); }
    }
    private async Task DiscoveryLoop()
    {
        try {while(!lifetime.IsCancellationRequested){await Discover();await Task.Delay(5000,lifetime.Token);}}
        catch(OperationCanceledException) {}
    }
    private async Task Discover()
    {
        if(searching || Model.IsSending || Model.IsPairing)return;searching=true;
        try {
            var devices=await Discovery.Find(lifetime.Token);if(Model.IsPairing || Model.IsSending)return;
            foreach(var device in devices){var old=Model.Devices.FirstOrDefault(x=>x.Fingerprint==device.Fingerprint);if(old==null)Model.Devices.Add(device);else if(old.Address!=device.Address){var selected=Model.SelectedDevice==old;Model.Devices.Remove(old);Model.Devices.Add(device);if(selected)Model.SelectedDevice=device;}}
            if(Model.SelectedDevice==null)Model.SelectedDevice=Model.Devices.FirstOrDefault(d=>PairStore.Load(d.Fingerprint)!=null) ?? Model.Devices.FirstOrDefault();
            if(Model.SelectedDevice!=null)await TryReconnect();
            else if(Model.SelectedDevice==null)Model.DeviceStatus="No console found yet. Check Wi-Fi and enable receiving on Android. Guest networks may block device discovery.";
        } catch(OperationCanceledException) {} catch(Exception) {Model.DeviceStatus="Discovery unavailable. Check your private-network firewall settings or enter the Android IP address.";}
        finally {searching=false;}
    }
    private async Task TryReconnect()
    {
        if(connecting || Model.SelectedDevice==null)return;connecting=true;
        var device=Model.SelectedDevice;var generation=connectionGeneration;
        try {
            var pair=PairStore.Load(device.Fingerprint);if(pair==null){Model.DeviceStatus="Console found. Compare its identity below, then enter the pairing code from Android.";return;}
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);timeout.CancelAfter(4000);
            using var client=new ProtocolClient(device,pair.Token);var receiver=await client.Check(timeout.Token);
            if(Model.SelectedDevice!=device || connectionGeneration!=generation)return;
            ApplyTheme(receiver.Theme);
            var changed=Model.Phone.ObserveSession(receiver.Session);var expired=Model.Phone.Expire();
            var refresh=!Model.Connected || !Model.Phone.HasSnapshot || changed || expired;
            token=pair.Token;Model.InventorySupported=receiver.Inventory;Model.Connected=true;
            if(!receiver.Inventory)Model.Phone.Invalidate("Update RetrOS on Android to browse phone files.");
            else if(refresh && !Model.Phone.IsLoading)await RefreshPhone();
            if(Model.SelectedDevice!=device || connectionGeneration!=generation)return;
            Model.DeviceStatus=$"Connected to {device.Name}. Ready to receive your queue.";
        } catch(Exception) {if(Model.SelectedDevice==device && connectionGeneration==generation){token=null;Model.Connected=false;Model.DeviceStatus="Console offline or pairing expired. Enable receiving on Android; a forgotten connection needs a new code.";}}
        finally {connecting=false;}
    }
    private void ShowQueue(object sender,RoutedEventArgs e)=>Model.BrowsePhone=false;
    private ConsoleManagerWindow? managerWindow;
    private void ManageConsole(object sender,RoutedEventArgs e)
    {
        if(Model.SelectedDevice==null || token==null || !Model.Connected)return;
        if(managerWindow!=null){managerWindow.Activate();return;}
        var device=Model.SelectedDevice;
        managerWindow=new ConsoleManagerWindow(device,token){Owner=this};
        managerWindow.Closed+=(_,_)=>managerWindow=null;
        managerWindow.Show();
    }
    private void ShowPhone(object sender,RoutedEventArgs e)=>Model.BrowsePhone=true;
    private async void RefreshPhoneClicked(object sender,RoutedEventArgs e){try {await RefreshPhone();}catch(OperationCanceledException) {}}
    private async Task RefreshPhone(CancellationToken cancellation=default)
    {
        using var stop=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token,cancellation);
        await phoneRefreshLock.WaitAsync(stop.Token);
        try {
            if(!Model.CanRefreshPhone || Model.SelectedDevice==null || token==null)return;
            var device=Model.SelectedDevice;var generation=connectionGeneration;
            try {
            using var client=new ProtocolClient(device,token);
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(stop.Token);timeout.CancelAfter(4000);
            var receiver=await client.Check(timeout.Token);
            if(Model.SelectedDevice!=device || connectionGeneration!=generation || stop.IsCancellationRequested)return;
            ApplyTheme(receiver.Theme);
            Model.Phone.ObserveSession(receiver.Session);
            if(!receiver.Inventory){Model.InventorySupported=false;Model.Phone.Invalidate("Update RetrOS on Android to browse phone files.");return;}
            await Model.Phone.Refresh(client.Library,stop.Token);
            } catch(OperationCanceledException) when(stop.IsCancellationRequested) {throw;}
            catch(Exception) {if(Model.SelectedDevice==device && connectionGeneration==generation){Model.Connected=false;Model.Phone.Invalidate("Phone connection interrupted.");}}
        } finally {phoneRefreshLock.Release();}
    }
    private async void FindDevices(object sender,RoutedEventArgs e)=>await Discover();
    private void ApplyTheme(ConsolePalette? palette){currentPalette=palette;ConsolePalette.Apply(Resources,palette);if(helpWindow!=null)ConsolePalette.Apply(helpWindow.Resources,palette);AmbientScene.SetPalette(palette);Model.ThemeStatus=palette==null?"Companion theme":palette.Ambient==null?"Console theme synced":"Console theme & background synced";}
    private async void DeviceChanged(object sender,System.Windows.Controls.SelectionChangedEventArgs e){managerWindow?.Close();connectionGeneration++;token=null;IdentityCheck.IsChecked=false;CodeBox.Clear();await TryReconnect();}
    private async void ManualConnect(object sender,RoutedEventArgs e)
    {
        try {
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);timeout.CancelAfter(5000);
            var device=await Discovery.Probe(AddressBox.Text.Trim(),43822,timeout.Token);if(Model.IsPairing || Model.IsSending)return;
            var existing=Model.Devices.FirstOrDefault(x=>x.Fingerprint==device.Fingerprint);
            if(existing!=null)Model.Devices.Remove(existing);Model.Devices.Add(device);Model.SelectedDevice=device;await TryReconnect();
        } catch(Exception){Model.DeviceStatus="Could not reach that address. Check the IP displayed on Android, the receiver and your network.";}
    }
    private async void PairDevice(object sender,RoutedEventArgs e)
    {
        if(Model.SelectedDevice==null || Model.IsPairing)return;
        if(IdentityCheck.IsChecked!=true || CodeBox.Text.Length!=6 || CodeBox.Text.Any(c=>!char.IsAsciiDigit(c))){Model.DeviceStatus="Compare the device identity with Android, tick the confirmation and enter its six-digit code.";return;}
        var device=Model.SelectedDevice;var code=CodeBox.Text;Model.IsPairing=true;
        try {
            using var timeout=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);timeout.CancelAfter(10000);
            using var client=new ProtocolClient(device);var paired=await client.Pair(code,timeout.Token);
            PairStore.Save(new(device.Fingerprint,paired,device.Name));if(Model.SelectedDevice==device){CodeBox.Clear();await TryReconnect();}
        } catch(Exception ex){if(Model.SelectedDevice==device)Model.DeviceStatus=Friendly(ex);}
        finally {Model.IsPairing=false;}
    }
    private void ForgetDevice(object sender,RoutedEventArgs e){if(!Model.CanForget || Model.SelectedDevice==null)return;managerWindow?.Close();connectionGeneration++;PairStore.Forget(Model.SelectedDevice.Fingerprint);token=null;Model.Connected=false;ApplyTheme(null);Model.DeviceStatus="Connection forgotten on Windows. For revocation, choose Forget paired computer on Android too.";}
    private async void AddFiles(object sender,RoutedEventArgs e){var dialog=new OpenFileDialog{Multiselect=true,Title="Choose games to send",Filter="All files|*.*"};if(dialog.ShowDialog(this)==true)await AddPaths(dialog.FileNames);}
    private async void AddFolder(object sender,RoutedEventArgs e){var dialog=new OpenFolderDialog{Title="Choose a game folder (disc tracks are kept together)",Multiselect=true};if(dialog.ShowDialog(this)==true)await AddPaths(dialog.FolderNames);}
    private void SearchFolders(object sender,TextChangedEventArgs e)
    {
        if(DestinationBox?.ItemsSource==null)return;
        var search=FolderSearch.Text.Trim();var selected=Model.Destination;
        CollectionViewSource.GetDefaultView(DestinationBox.ItemsSource).Filter=item=>item is SystemDestination d && (d.Id.Length==0 || d.Id.Contains(search,StringComparison.OrdinalIgnoreCase) || d.Label.Contains(search,StringComparison.OrdinalIgnoreCase));
        // Filtering never silently changes the destination for dropped files.
        if(DestinationBox.Items.Contains(selected))DestinationBox.SelectedItem=selected;
        FolderCount.Text=$"{DestinationBox.Items.Count-1} / {Destinations.Count-1}";
    }
    private void DestinationChanged(object sender,SelectionChangedEventArgs e)
    {if(DestinationBox.SelectedItem is SystemDestination d)Model.Destination=d;}
    private void FilesDragOver(object sender,DragEventArgs e)
    {e.Effects=Model.CanEdit && e.Data.GetDataPresent(DataFormats.FileDrop)?DragDropEffects.Copy:DragDropEffects.None;e.Handled=true;}
    private SystemDestination? FolderAt(DragEventArgs e)
    {
        if(e.OriginalSource is DependencyObject source && ItemsControl.ContainerFromElement(DestinationBox,source) is ListBoxItem row)
            return row.DataContext as SystemDestination;
        var node=DestinationBox.InputHitTest(e.GetPosition(DestinationBox)) as DependencyObject;
        while(node!=null && node is not ListBoxItem)node=VisualTreeHelper.GetParent(node);
        return (node as ListBoxItem)?.DataContext as SystemDestination;
    }
    private void FolderDragOver(object sender,DragEventArgs e)
    {
        var folder=FolderAt(e);e.Effects=Model.CanEdit && folder!=null && e.Data.GetDataPresent(DataFormats.FileDrop)?DragDropEffects.Copy:DragDropEffects.None;
        SetDropTarget(e.Effects==DragDropEffects.Copy ? DestinationBox.ItemContainerGenerator.ContainerFromItem(folder) as ListBoxItem : null);e.Handled=true;
    }
    private void SetDropTarget(ListBoxItem? target) {if(dropTarget!=null)dropTarget.Tag=null;dropTarget=target;if(target!=null)target.Tag="drop";}
    private void FolderDragLeft(object sender,DragEventArgs e)=>SetDropTarget(null);
    private async void FolderDropped(object sender,DragEventArgs e)
    {
        e.Handled=true;var folder=FolderAt(e);SetDropTarget(null);
        if(Model.CanEdit && folder!=null && e.Data.GetData(DataFormats.FileDrop) is string[] files){DestinationBox.SelectedItem=folder;await AddPaths(files,folder.Id);}
    }
    private async void FilesDropped(object sender,DragEventArgs e)
    {e.Handled=true;if(Model.CanEdit && e.Data.GetData(DataFormats.FileDrop) is string[] files)await AddPaths(files);}
    public async Task AddPaths(IEnumerable<string> paths,string? destinationOverride=null)
    {
        if(!Model.CanEdit)return;
        Model.Meter.Reset();
        Model.BrowsePhone=false;
        using var operation=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);indexing=operation;
        Model.IsCancelling=false;Model.IsIndexing=true;Model.TransferStatus="Reading selected folders… Cancel keeps your existing queue.";
        var known=Model.Candidates.Select(x=>x.RelativePath).ToArray();
        var destination=destinationOverride ?? Model.Destination.Id;
        try {
            var result=await Task.Run(()=>QueueIndexer.Index(paths,known,operation.Token,destination),operation.Token);
            if(Model.Connected && Model.InventorySupported)await RefreshPhone(operation.Token);
            QueueIndexer.Commit(Model.Candidates,result,operation.Token);
            Model.TransferStatus=$"{result.Files.Count} files added to this selection. {result.Skipped} unsupported, duplicate or inaccessible files skipped."+(result.Capped?" Selection limit reached (10,000 files, including those already on the phone). Clear this selection before adding another batch.":"");
        }
        catch(OperationCanceledException){Model.TransferStatus="Folder indexing cancelled. Your existing queue is unchanged.";}
        catch(InvalidOperationException ex){Model.TransferStatus=ex.Message;}
        catch(Exception){Model.TransferStatus="Could not read the selected files. Your existing queue is unchanged. Check access and try again.";}
        finally {indexing=null;Model.IsIndexing=false;Model.IsCancelling=false;Model.Replan();}
    }
    private void ClearQueue(object sender,RoutedEventArgs e){Model.ClearPlan();Model.TransferStatus="Selection cleared.";}
    private async void SendQueue(object sender,RoutedEventArgs e)=>await Send();
    public async Task Send()
    {
        if(Model.SelectedDevice==null || token==null || !Model.CanSend)return;
        Model.Meter.Reset();
        var device=Model.SelectedDevice;
        using(var prepare=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token)) {
            indexing=prepare;Model.IsIndexing=true;Model.IsCancelling=false;Model.TransferStatus="Checking the phone for missing files…";
            try {
                await RefreshPhone(prepare.Token);prepare.Token.ThrowIfCancellationRequested();
                if(Model.SelectedDevice!=device || !Model.Connected || !Model.Phone.IsFresh) {
                    Model.TransferStatus="Could not complete the phone check. Nothing was sent; your selection is kept.";return;
                }
            } catch(OperationCanceledException) {Model.TransferStatus="Phone check cancelled. Nothing was sent; your selection is kept.";return;}
            finally {indexing=null;Model.IsIndexing=false;Model.IsCancelling=false;Model.Replan();}
        }
        if(Model.Queue.Count==0){Model.TransferStatus="All selected files are already on the phone. Nothing was transferred.";return;}
        var preserved=Model.AlreadyPresent;
        Model.Meter.Start(Model.Queue.Select(file=>file.Length));meterTimer.Start();ConnectionPane.ScrollToTop();
        Model.TransferStatus=$"Sending {Model.Queue.Count} missing files.";
        transfer=CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);Model.IsCancelling=false;Model.IsSending=true;Model.Phone.Invalidate("Transfers in progress.");
        var cancellation=transfer.Token;var finished=0;
        using var client=new ProtocolClient(Model.SelectedDevice,token);
        try {
            foreach(var item in Model.Queue.Where(x=>!x.Done)) {
                cancellation.ThrowIfCancellationRequested();item.Status="Checking source";
                var meterId=Model.Meter.BeginFile(item.Length);var accepting=true;
                var progress=new Progress<(long,long,string)>(value=>{if(!accepting || item.Done || cancellation.IsCancellationRequested)return;Model.Meter.Report(meterId,value.Item1,value.Item2,value.Item3);item.Percent=value.Item2==0?0:Math.Min(99,value.Item1*100d/value.Item2);item.Status=$"{value.Item3} · {value.Item1/1000000d:F1} / {value.Item2/1000000d:F1} MB";});
                try {var result=await client.Send(item.Path,item.RelativePath,progress,cancellation);Model.Meter.Acknowledge(meterId,result.Length,result.Uploaded);item.Done=true;item.Percent=100;item.Status=result.Uploaded?"Verified on Android":"Already present · checksum verified";finished++;}
                catch(OperationCanceledException){item.Status="Cancelled · safe to retry";throw;}
                catch(Exception ex){Model.Meter.Fail(meterId);item.Status=Friendly(ex);Model.TransferStatus="A file needs attention. Remaining files will still be attempted.";}
                finally {accepting=false;}
            }
            Model.TransferStatus=finished>0?$"{finished} missing files verified. {preserved} existing files skipped and preserved.":"No new files were verified. Review the queue messages and retry the files that need attention.";
        } catch(OperationCanceledException){Model.TransferStatus="Transfer cancelled. Completed files are kept; unfinished files can be retried.";}
        catch(Exception ex){Model.TransferStatus=Friendly(ex);Model.Connected=false;}
        finally {
            meterTimer.Stop();Model.Meter.Finish(cancellation.IsCancellationRequested);
            if(finished>0 && !lifetime.IsCancellationRequested) {
                try {using var scanTimeout=CancellationTokenSource.CreateLinkedTokenSource(cancellation);scanTimeout.CancelAfter(15000);await client.Scan(scanTimeout.Token);Model.TransferStatus+=" Android library scan requested.";}
                catch(OperationCanceledException) when(cancellation.IsCancellationRequested) {Model.TransferStatus="Transfer cancelled. Completed files are kept; unfinished files can be retried. Open Folders → Scan on Android if completed games have not appeared.";}
                catch {Model.TransferStatus+=" Open Folders → Scan on Android to index completed transfers.";}
            }
            Model.IsSending=false;Model.IsCancelling=false;transfer.Dispose();transfer=null;
            if(!lifetime.IsCancellationRequested){try {await RefreshPhone();}catch(OperationCanceledException) {}}
            Model.Replan();
        }
    }
    private void CancelTransfer(object sender,RoutedEventArgs e)
    {
        if(!Model.CanCancel)return;
        Model.IsCancelling=true;Model.TransferStatus=Model.IsIndexing?"Cancelling folder indexing… Your existing queue will be kept.":"Cancelling transfer… Completed files will be kept.";
        indexing?.Cancel();transfer?.Cancel();
    }
    private void WindowClosing(object? sender,CancelEventArgs e)
    {
        if(Model.IsSending && MessageBox.Show(this,"Cancel the active transfer and close? Completed files are kept.","Transfer in progress",MessageBoxButton.YesNo,MessageBoxImage.Question)!=MessageBoxResult.Yes){e.Cancel=true;return;}
        lifetime.Cancel();meterTimer.Stop();Model.Phone.Invalidate("Companion closed.");indexing?.Cancel();transfer?.Cancel();
    }
    private static string Friendly(Exception ex)=>ex is InvalidOperationException or InvalidDataException?ex.Message:ex is OperationCanceledException?"Connection timed out or was cancelled. Retry when the console is ready.":"Connection or file access failed. Check the phone, available storage and your network, then retry.";
    private void Render(string path){UpdateLayout();var bitmap=new RenderTargetBitmap((int)ActualWidth,(int)ActualHeight,96,96,PixelFormats.Pbgra32);bitmap.Render(this);var encoder=new PngBitmapEncoder();encoder.Frames.Add(BitmapFrame.Create(bitmap));using var stream=File.Create(path);encoder.Save(stream);}
}
