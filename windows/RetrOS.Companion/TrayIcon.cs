using System.Windows;
using Forms=System.Windows.Forms;

namespace RetrOS.Companion;

public partial class MainWindow
{
    private Forms.NotifyIcon? tray;
    private System.Drawing.Icon? trayImage;
    private WindowState restoreState=WindowState.Normal;
    private void InitializeTray()
    {
        try {
            using var stream=Application.GetResourceStream(new Uri("pack://application:,,,/Assets/retros.ico")).Stream;
            using var source=new System.Drawing.Icon(stream);
            trayImage=(System.Drawing.Icon)source.Clone();
            var menu=new Forms.ContextMenuStrip();
            menu.Items.Add("Open RetrOS",null,(_,_)=>Dispatcher.Invoke(RestoreFromTray));
            menu.Items.Add("Exit",null,(_,_)=>Dispatcher.Invoke(()=>{RestoreFromTray();Close();}));
            tray=new Forms.NotifyIcon{Icon=trayImage,Text="RetrOS Companion",ContextMenuStrip=menu,Visible=true};
            tray.DoubleClick+=(_,_)=>Dispatcher.Invoke(RestoreFromTray);
            StateChanged+=(_,_)=>{if(WindowState==WindowState.Minimized && tray?.Visible==true)Hide();else if(WindowState!=WindowState.Minimized)restoreState=WindowState;};
            Closed+=(_,_)=>{tray.Visible=false;tray.ContextMenuStrip?.Dispose();tray.Dispose();tray=null;trayImage?.Dispose();trayImage=null;};
        } catch {tray?.Dispose();tray=null;trayImage?.Dispose();trayImage=null;}
    }
    private void RestoreFromTray(){Show();WindowState=restoreState;Activate();}
}
