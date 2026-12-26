using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;

namespace Novrin.Study;

public partial class MainWindow : Window
{
    public MainWindow() => InitializeComponent();

    private void Close_Click(object sender, RoutedEventArgs e) => Close();

    private async void Report_Click(object sender, RoutedEventArgs e)
    {
        if ((DataContext as AppViewModel)?.Current is not TopicViewModel topic || ReportDialog.Ask(this) is not { } note) return;
        if (await topic.ReportAsync(note))
            MessageBox.Show(this, "Thank you! Your note was sent to your parent.", "Novrin Study", MessageBoxButton.OK, MessageBoxImage.Information);
    }

    /// <summary>A–D or 1–4 choose an option in practice and in the test (not while typing in a text box).</summary>
    private async void Window_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        if (Keyboard.FocusedElement is TextBox || (DataContext as AppViewModel)?.Current is not TopicViewModel topic) return;
        int index = e.Key switch
        {
            Key.A or Key.D1 or Key.NumPad1 => 0,
            Key.B or Key.D2 or Key.NumPad2 => 1,
            Key.C or Key.D3 or Key.NumPad3 => 2,
            Key.D or Key.D4 or Key.NumPad4 => 3,
            _ => -1,
        };
        if (index < 0 || !(topic.IsPractice || topic.IsTest) || !topic.IsObjective) return;
        e.Handled = true;
        await topic.PressOption(index);
    }
}
