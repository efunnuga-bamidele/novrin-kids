using System.Windows;
using System.Windows.Controls;

namespace Novrin.Study;

/// <summary>"This looks wrong": asks the child what is wrong. Returns the note, or null when cancelled or empty.</summary>
internal static class ReportDialog
{
    public static string? Ask(Window owner)
    {
        var box = new TextBox { AcceptsReturn = true, TextWrapping = TextWrapping.Wrap, MinHeight = 160, FontSize = 22, MaxLength = 500, Margin = new Thickness(0, 12, 0, 12) };
        var send = new Button { Content = "Send to my parent" };
        var cancel = new Button { Content = "Cancel", IsCancel = true };
        var buttons = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Children = { cancel, send } };
        var panel = new StackPanel { Margin = new Thickness(24) };
        panel.Children.Add(new TextBlock { Text = "What looks wrong? Tell your parent in a few words.", FontSize = 22, TextWrapping = TextWrapping.Wrap });
        panel.Children.Add(box);
        panel.Children.Add(buttons);
        var dialog = new Window
        {
            Owner = owner, Title = "This looks wrong", Content = panel, Width = 700, SizeToContent = SizeToContent.Height,
            WindowStartupLocation = WindowStartupLocation.CenterOwner, ResizeMode = ResizeMode.NoResize, ShowInTaskbar = false,
        };
        send.Click += (_, _) => dialog.DialogResult = true;
        dialog.Loaded += (_, _) => box.Focus();
        return dialog.ShowDialog() == true && box.Text.Trim() is { Length: > 0 } note ? note : null;
    }
}
