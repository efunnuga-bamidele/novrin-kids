using System.Windows;
using System.Windows.Threading;

namespace Novrin.Study;

public partial class App : Application
{
    private AppViewModel? _vm;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        _vm = new AppViewModel(new PipeStudyClient());
        // A child never sees a crash dialog: anything unexpected shows the calm "updating" screen with Retry.
        DispatcherUnhandledException += (_, args) => { args.Handled = true; _vm.ShowUpdating(); };
        var window = new MainWindow { DataContext = _vm };
        MainWindow = window;
        window.Show();
        _ = _vm.StartAsync();
    }
}
