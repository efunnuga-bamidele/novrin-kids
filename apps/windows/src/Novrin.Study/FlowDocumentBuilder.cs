using System.Globalization;
using System.Windows;
using System.Windows.Data;
using System.Windows.Documents;
using System.Windows.Media;

namespace Novrin.Study;

/// <summary>Turns <see cref="MarkdownModel"/> blocks into a WPF FlowDocument with large, readable text.</summary>
public static class FlowDocumentBuilder
{
    private static readonly FontFamily Mono = new("Consolas");
    private static readonly Brush CodeBackground = new SolidColorBrush(Color.FromRgb(0xF1, 0xF3, 0xF5));
    private static readonly Brush HeaderBackground = new SolidColorBrush(Color.FromRgb(0xE7, 0xF0, 0xFA));

    static FlowDocumentBuilder()
    {
        CodeBackground.Freeze();
        HeaderBackground.Freeze();
    }

    public static FlowDocument Build(string? markdown, double fontSize = 24)
    {
        var doc = new FlowDocument { FontSize = fontSize, FontFamily = new FontFamily("Segoe UI"), PagePadding = new Thickness(4), TextAlignment = TextAlignment.Left };
        foreach (var block in MarkdownModel.Parse(markdown)) doc.Blocks.Add(ToBlock(block, fontSize));
        return doc;
    }

    private static Block ToBlock(MdBlock block, double size) => block switch
    {
        MdHeading h => Heading(h, size),
        MdList l => ToList(l, size),
        MdTable t => ToTable(t),
        MdCode c => Code(c),
        MdParagraph p => Para(p.Runs),
        _ => new Paragraph(),
    };

    private static Paragraph Heading(MdHeading h, double size)
    {
        var p = Para(h.Runs);
        p.FontSize = size * (h.Level switch { 1 => 1.6, 2 => 1.35, 3 => 1.15, _ => 1.0 });
        p.FontWeight = FontWeights.Bold;
        p.Margin = new Thickness(0, size * 0.6, 0, size * 0.3);
        return p;
    }

    private static List ToList(MdList l, double size)
    {
        var list = new List { MarkerStyle = l.Ordered ? TextMarkerStyle.Decimal : TextMarkerStyle.Disc, StartIndex = Math.Max(1, l.Start) };
        foreach (var itemBlocks in l.Items)
        {
            var item = new ListItem();
            foreach (var b in itemBlocks) item.Blocks.Add(ToBlock(b, size));
            list.ListItems.Add(item);
        }
        return list;
    }

    private static Table ToTable(MdTable t)
    {
        var table = new Table { CellSpacing = 0, BorderBrush = Brushes.Gray, BorderThickness = new Thickness(1) };
        int columns = t.Rows.Count == 0 ? 0 : t.Rows.Max(r => r.Cells.Count);
        for (int i = 0; i < columns; i++) table.Columns.Add(new TableColumn());
        var group = new TableRowGroup();
        foreach (var row in t.Rows)
        {
            var tr = new TableRow();
            foreach (var cell in row.Cells)
            {
                var tc = new TableCell(Para(cell)) { BorderBrush = Brushes.Gray, BorderThickness = new Thickness(0.5), Padding = new Thickness(8, 4, 8, 4) };
                if (row.IsHeader) { tc.FontWeight = FontWeights.Bold; tc.Background = HeaderBackground; }
                tr.Cells.Add(tc);
            }
            group.Rows.Add(tr);
        }
        table.RowGroups.Add(group);
        return table;
    }

    private static Paragraph Code(MdCode c)
    {
        var p = new Paragraph { FontFamily = Mono, Background = CodeBackground, Padding = new Thickness(12) };
        var lines = c.Text.Replace("\r", "").Split('\n');
        for (int i = 0; i < lines.Length; i++)
        {
            if (i > 0) p.Inlines.Add(new LineBreak());
            p.Inlines.Add(new Run(lines[i]));
        }
        return p;
    }

    private static Paragraph Para(IReadOnlyList<MdRun> runs)
    {
        var p = new Paragraph();
        foreach (var r in runs)
        {
            if (r.LineBreak) { p.Inlines.Add(new LineBreak()); continue; }
            var run = new Run(r.Text);
            if (r.Bold) run.FontWeight = FontWeights.Bold;
            if (r.Italic) run.FontStyle = FontStyles.Italic;
            if (r.Code) { run.FontFamily = Mono; run.Background = CodeBackground; }
            p.Inlines.Add(run);
        }
        return p;
    }
}

/// <summary>Binding converter: markdown string → FlowDocument.</summary>
public sealed class MarkdownConverter : IValueConverter
{
    public double FontSize { get; set; } = 24;

    public object Convert(object? value, Type targetType, object? parameter, CultureInfo culture) => FlowDocumentBuilder.Build(value as string, FontSize);

    public object ConvertBack(object? value, Type targetType, object? parameter, CultureInfo culture) => throw new NotSupportedException();
}
