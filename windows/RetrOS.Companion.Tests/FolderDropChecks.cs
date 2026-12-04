using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using RetrOS.Companion;

static class FolderDropChecks
{
    // Real compiled routed handlers, synthetic WPF events. No Explorer/OLE claim.
    public static void Run()
    {
        SynchronizationContext.SetSynchronizationContext(new DispatcherSynchronizationContext());
        var folder=Path.Combine(Path.GetTempPath(),"retros-drop-"+Guid.NewGuid());
        Directory.CreateDirectory(folder);
        var file=Path.Combine(folder,"Original test.nes");File.WriteAllBytes(file,[1,2,3]);
        var window=new MainWindow();
        try
        {
            Layout(window,1340,860);
            var list=(ListBox)window.FindName("DestinationBox");
            var search=(TextBox)window.FindName("FolderSearch");
            search.Text="famicom";Layout(window,1340,860);
            var searchHost=(ScrollViewer)search.Template.FindName("PART_ContentHost",search);
            Check(searchHost.ViewportHeight>=search.FontSize && search.GetRectFromCharacterIndex(0).Height>=search.FontSize,
                "typed folder search has a visible text viewport without duplicated padding");
            var codeBox=(TextBox)window.FindName("CodeBox");codeBox.Text="123456";Layout(window,1340,860);
            Check(((ScrollViewer)codeBox.Template.FindName("PART_ContentHost",codeBox)).ViewportHeight>=codeBox.FontSize,
                "larger pairing text has a visible text viewport");codeBox.Clear();
            var target=SystemFolders.Destinations.Single(d=>d.Id=="famicom");
            var row=(ListBoxItem)list.ItemContainerGenerator.ContainerFromItem(target);
            var hover=Drop(file,row);hover.RoutedEvent=DragDrop.DragOverEvent;row.RaiseEvent(hover);
            Check(window.Model.Destination.Id=="" && Equals(row.Tag,"drop"),"drag hover highlights a folder without changing the selected destination");
            var leave=Drop(file,row);leave.RoutedEvent=DragDrop.DragLeaveEvent;row.RaiseEvent(leave);
            Check(row.Tag==null && window.Model.Destination.Id=="","cancelled drag clears highlighting and preserves destination");
            window.Model.BrowsePhone=true;
            var drag=Drop(file,row);
            row.RaiseEvent(drag);
            Pump(()=>!window.Model.IsIndexing);
            Check(!window.Model.BrowsePhone && drag.Handled && window.Model.Queue.Count==1 && window.Model.Queue[0].RelativePath=="famicom/Original test.nes",
                "routed folder drop chooses its row exactly once without bubbling into the window queue");
            search.Text="ps3";Layout(window,1340,860);
            Check(window.Model.Destination.Id=="famicom" && window.Model.DestinationLabel=="To /famicom",
                "searching away from the selected row retains the visible destination banner");
            target=SystemFolders.Destinations.Single(d=>d.Id=="ps3");list.SelectedItem=target;
            var backgroundDrop=Drop(file,window);window.RaiseEvent(backgroundDrop);Pump(()=>!window.Model.IsIndexing);
            Check(backgroundDrop.Handled && window.Model.Queue.Select(q=>q.RelativePath).SequenceEqual(new[]{"famicom/Original test.nes","ps3/Original test.nes"}),
                "window drop uses current destination and preserves earlier queued paths");
            window.Model.IsSending=true;
            var blocked=Drop(file,window);window.RaiseEvent(blocked);
            Check(window.Model.Queue.Count==2,"active transfer rejects a new window drop");window.Model.IsSending=false;
            search.Text="";list.SelectedItem=SystemFolders.Destinations[0];
            window.Model.TransferStatus="2 files added to this selection.";
            Snapshot(window,"companion-queue",1340,860,96);
            Snapshot(window,"companion-minimum",1100,700,96);
            Snapshot(window,"companion-density150",1100,700,144);
            window.Model.ClearPlan();window.Model.TransferStatus="Add games or drop a folder to begin.";window.Model.Refresh();
            Snapshot(window,"companion-compact",620,540,96);
            Check(((Border)window.FindName("DropArea")).ActualHeight>=72,"compact workspace has room for the complete drop prompt");
            var panes=(WrapPanel)window.FindName("CompactTabs");
            Check(panes.Visibility==Visibility.Visible,"compact layout exposes the workspace switcher");
            Check(panes.Children.OfType<RadioButton>().SingleOrDefault(c=>c.IsChecked==true)?.Tag.ToString()=="2",
                "the visible Transfers workspace is marked as selected on entry");
            foreach(var choice in panes.Children.OfType<RadioButton>()) {
                choice.IsChecked=true;
                var expected=choice.Tag.ToString() switch { "0"=>"FolderPane", "2"=>"TransferPane", _=>"ConnectionPane" };
                foreach(var pane in new[]{"FolderPane","TransferPane","ConnectionPane"})
                    Check(((FrameworkElement)window.FindName(pane)).Visibility==(pane==expected?Visibility.Visible:Visibility.Collapsed),
                        $"compact {choice.Content} selects the correct workspace");
            }
            Snapshot(window,"companion-empty",1340,860,96);
            Check(panes.Visibility==Visibility.Collapsed,"widening restores the three-column workspace");
            var phoneLoad=window.Model.Phone.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,[new("snes/Original test.sfc",8192),new("snes/Second game.sfc",16384),new("psx/Disc/Test.cue",128)])),CancellationToken.None);
            Pump(()=>phoneLoad.IsCompleted);phoneLoad.GetAwaiter().GetResult();
            window.Model.BrowsePhone=true;search.Text="snes";list.SelectedItem=SystemFolders.Destinations.Single(d=>d.Id=="snes");
            Check(window.Model.PhoneFiles.Cast<PhoneFile>().Count()==2,"phone view filters by exact destination folder");
            window.Model.PhoneSearch="Second";Layout(window,1340,860);
            var phoneSearch=Descendants<TextBox>((FrameworkElement)window.Content).Single(box=>System.Windows.Automation.AutomationProperties.GetName(box)=="Search phone files");
            Check(((ScrollViewer)phoneSearch.Template.FindName("PART_ContentHost",phoneSearch)).ViewportHeight>=phoneSearch.FontSize,
                "typed phone search has a visible text viewport");
            Check(window.Model.PhoneFiles.Cast<PhoneFile>().Single().Title=="Second game","phone search filters within the chosen folder");
            Snapshot(window,"companion-phone-search",1340,860,96);
            window.Model.PhoneSearch="";
            Snapshot(window,"companion-phone-files",1340,860,96);
            Snapshot(window,"companion-phone-minimum",1100,700,96);
            window.Model.Connected=true;window.Model.DeviceStatus="Synthetic console · fixture preview.";window.Model.BrowsePhone=false;
            window.Model.Candidates.AddRange([new(file,"snes/Original test.sfc"),new(file,"snes/Second game.sfc"),new(file,"snes/New test.sfc")]);
            window.Model.Replan();window.Model.TransferStatus="3 files added to this selection.";
            Check(window.Model.Queue.Count==1 && window.Model.AlreadyPresent==2,"compiled queue shows only the missing file and a preserved count");
            Snapshot(window,"companion-missing-files",1340,860,96);
            Snapshot(window,"companion-missing-minimum",1100,700,96);
            phoneLoad=window.Model.Phone.Refresh(_=>Task.FromResult(new PhoneSnapshot(DateTimeOffset.UtcNow,window.Model.Candidates.Select(f=>new PhoneFile(f.RelativePath,f.Length)).ToArray())),CancellationToken.None);
            Pump(()=>phoneLoad.IsCompleted);phoneLoad.GetAwaiter().GetResult();
            Snapshot(window,"companion-all-present",1340,860,96);
            Snapshot(window,"companion-all-present-minimum",1100,700,96);
            ConsolePaletteChecks.Run(window);
            AmbientChecks.Run(window);
            ConsolePalette.Apply(window.Resources,ConsolePaletteChecks.Parse(ConsolePaletteChecks.Ember()));
            window.Model.ThemeStatus="Console theme synced";
            window.Model.ClearPlan();
            var previewFirst=Path.Combine(folder,"Original progress one.dat");var previewSecond=Path.Combine(folder,"Original progress two.dat");
            using(var stream=File.Create(previewFirst))stream.SetLength(20_000_000);
            using(var stream=File.Create(previewSecond))stream.SetLength(80_000_000);
            window.Model.Candidates.AddRange([new(previewFirst,"snes/Original progress one.dat"),new(previewSecond,"snes/Original progress two.dat")]);
            window.Model.Replan();window.Model.IsSending=true;window.Model.TransferStatus="Sending 2 missing files.";
            window.Model.Queue[0].Percent=40;window.Model.Queue[0].Status="Sending";
            window.Model.Meter.Start([20_000_000L,80_000_000L]);var meterFile=window.Model.Meter.BeginFile(20_000_000);
            window.Model.Meter.Report(meterFile,0,20_000_000,"Sending");
            var sample=Task.Delay(650);Pump(()=>sample.IsCompleted);
            window.Model.Meter.Report(meterFile,8_000_000,20_000_000,"Sending");
            Snapshot(window,"companion-transfer-ember",1340,860,96);
            Snapshot(window,"companion-transfer-ember-minimum",1100,700,96);
            Check(window.Model.Meter.Speed!="—" && window.Model.Meter.Remaining.StartsWith("~"),"rendered overall transfer displays measured speed and estimated remaining time");
            var dark=ConsolePaletteChecks.Ember();dark["accent"]="#000000";dark["onAccent"]="#FFFFFF";dark["radius"]=0;
            ConsolePalette.Apply(window.Resources,ConsolePaletteChecks.Parse(dark));
            Snapshot(window,"companion-transfer-dark-accent",1100,700,96);
            window.Model.Queue[0].Percent=100;window.Model.Queue[0].Status="Verifying";
            window.Model.Meter.Report(meterFile,20_000_000,20_000_000,"Verifying");
            Snapshot(window,"companion-transfer-verifying",1100,700,96);
            Check(!window.IsVisible,"compiled window tests do not show a window or start network discovery");
        }
        finally {window.Model.IsSending=false;window.Close();Directory.Delete(folder,true);}
    }
    static DragEventArgs Drop(string file,DependencyObject target)
    {
        var data=new DataObject(DataFormats.FileDrop,new[]{file});
        var constructor=typeof(DragEventArgs).GetConstructors(BindingFlags.Instance|BindingFlags.NonPublic|BindingFlags.Public).Single(c=>c.GetParameters().Length==5);
        var args=constructor.GetParameters().Select(p=>p.ParameterType==typeof(IDataObject)?(object)data:
            p.ParameterType==typeof(DragDropEffects)?DragDropEffects.Copy:p.ParameterType==typeof(DragDropKeyStates)?DragDropKeyStates.LeftMouseButton:
            p.ParameterType==typeof(int)?1:p.ParameterType==typeof(Point)?new Point(10,10):(object)target).ToArray();
        var drag=(DragEventArgs)constructor.Invoke(args);drag.RoutedEvent=DragDrop.DropEvent;return drag;
    }
    static void Pump(Func<bool> done)
    {
        var frame=new DispatcherFrame();var start=DateTime.UtcNow;
        var timer=new DispatcherTimer(TimeSpan.FromMilliseconds(10),DispatcherPriority.Background,(_,_)=>{if(done() || (DateTime.UtcNow-start).TotalSeconds>10)frame.Continue=false;},Dispatcher.CurrentDispatcher);
        Dispatcher.PushFrame(frame);timer.Stop();Check(done(),"drop indexing completes without blocking the UI dispatcher");
    }
    static FrameworkElement Layout(MainWindow window,int width,int height)
    {
        window.Width=width;window.Height=height;
        var content=(FrameworkElement)window.Content;
        content.Measure(new Size(width-16,height-39));content.Arrange(new Rect(0,0,width-16,height-39));content.UpdateLayout();return content;
    }
    static void Snapshot(MainWindow window,string name,int width,int height,int dpi)
    {
        var content=Layout(window,width,height);
        FrameworkElement send=window.Model.BrowsePhone ? Descendants<ListBox>(content).Single(b=>System.Windows.Automation.AutomationProperties.GetName(b)=="Files on phone") : Descendants<Button>(content).Single(b=>Equals(b.Content,"Send missing  →"));
        var bounds=send.TransformToAncestor(content).TransformBounds(new Rect(send.RenderSize));
        Check(bounds.Bottom<=content.ActualHeight && bounds.Right<=content.ActualWidth && bounds.Width>160,"send control remains within "+width+"x"+height+" layout");
        var output=Environment.GetEnvironmentVariable("RETROS_UI_SNAPSHOT_DIR");if(string.IsNullOrEmpty(output))return;
        Directory.CreateDirectory(output);
        var bitmap=new RenderTargetBitmap((int)((width-16)*dpi/96d),(int)((height-39)*dpi/96d),dpi,dpi,PixelFormats.Pbgra32);
        var backdrop=new DrawingVisual();using(var dc=backdrop.RenderOpen())dc.DrawRectangle(window.Background,null,new Rect(0,0,width-16,height-39));bitmap.Render(backdrop);bitmap.Render(content);
        var png=new PngBitmapEncoder();png.Frames.Add(BitmapFrame.Create(bitmap));using var stream=File.Create(Path.Combine(output,name+".png"));png.Save(stream);
    }
    static IEnumerable<T> Descendants<T>(DependencyObject root) where T:DependencyObject
    {
        for(int i=0;i<VisualTreeHelper.GetChildrenCount(root);i++){var child=VisualTreeHelper.GetChild(root,i);if(child is T match)yield return match;foreach(var item in Descendants<T>(child))yield return item;}
    }
    static void Check(bool condition,string message){if(!condition)throw new Exception(message);Console.WriteLine("PASS "+message);}
}
