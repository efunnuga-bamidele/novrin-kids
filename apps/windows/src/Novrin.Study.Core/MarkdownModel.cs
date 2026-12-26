using Markdig;
using Markdig.Extensions.Tables;
using Markdig.Syntax;
using Markdig.Syntax.Inlines;

namespace Novrin.Study;

/// <summary>The lesson markdown Novrin Study renders: headings, paragraphs, lists, simple tables and code blocks.</summary>
public abstract record MdBlock;

public sealed record MdHeading(int Level, IReadOnlyList<MdRun> Runs) : MdBlock;

public sealed record MdParagraph(IReadOnlyList<MdRun> Runs) : MdBlock;

/// <param name="Items">Each item's own blocks (nested lists included).</param>
public sealed record MdList(bool Ordered, int Start, IReadOnlyList<IReadOnlyList<MdBlock>> Items) : MdBlock;

public sealed record MdTable(IReadOnlyList<MdTableRow> Rows) : MdBlock;

public sealed record MdTableRow(bool IsHeader, IReadOnlyList<IReadOnlyList<MdRun>> Cells);

public sealed record MdCode(string Text) : MdBlock;

/// <param name="LineBreak">A hard line break; <paramref name="Text"/> is empty.</param>
public sealed record MdRun(string Text, bool Bold = false, bool Italic = false, bool Code = false, bool LineBreak = false);

/// <summary>
/// Parses lesson markdown with Markdig into <see cref="MdBlock"/>s. Raw HTML is never interpreted (it stays literal text);
/// links show their text only; block quotes show their contents; anything else unknown is dropped.
/// </summary>
public static class MarkdownModel
{
    private static readonly MarkdownPipeline Pipeline = new MarkdownPipelineBuilder().UsePipeTables().DisableHtml().Build();

    public static IReadOnlyList<MdBlock> Parse(string? markdown) => Blocks(Markdown.Parse(markdown ?? "", Pipeline));

    private static List<MdBlock> Blocks(ContainerBlock container)
    {
        var blocks = new List<MdBlock>();
        foreach (var block in container)
        {
            switch (block)
            {
                case HeadingBlock h:
                    blocks.Add(new MdHeading(h.Level, Runs(h.Inline)));
                    break;
                case ParagraphBlock p:
                    blocks.Add(new MdParagraph(Runs(p.Inline)));
                    break;
                case ListBlock l:
                    blocks.Add(new MdList(l.IsOrdered, int.TryParse(l.OrderedStart, out int start) ? start : 1,
                        l.OfType<ListItemBlock>().Select(i => (IReadOnlyList<MdBlock>)Blocks(i)).ToList()));
                    break;
                case Table t:
                    blocks.Add(new MdTable(t.OfType<TableRow>().Select(r => new MdTableRow(r.IsHeader,
                        r.OfType<TableCell>().Select(CellRuns).ToList())).ToList()));
                    break;
                case CodeBlock code:   // fenced and indented
                    blocks.Add(new MdCode(code.Lines.ToString().TrimEnd('\n', '\r')));
                    break;
                case ContainerBlock other:   // block quotes and the like: their contents
                    blocks.AddRange(Blocks(other));
                    break;
            }
        }
        return blocks;
    }

    private static IReadOnlyList<MdRun> CellRuns(TableCell cell)
    {
        var runs = new List<MdRun>();
        foreach (var leaf in cell.Descendants<LeafBlock>())
        {
            if (runs.Count > 0) Add(runs, new MdRun(" "));
            Inlines(leaf.Inline, false, false, runs);
        }
        return runs;
    }

    private static List<MdRun> Runs(ContainerInline? inline)
    {
        var runs = new List<MdRun>();
        Inlines(inline, false, false, runs);
        return runs;
    }

    private static void Inlines(ContainerInline? container, bool bold, bool italic, List<MdRun> runs)
    {
        if (container is null) return;
        foreach (var inline in container)
        {
            switch (inline)
            {
                case LiteralInline l:
                    Add(runs, new MdRun(l.Content.ToString(), bold, italic));
                    break;
                case CodeInline c:
                    runs.Add(new MdRun(c.Content, bold, italic, Code: true));
                    break;
                case LineBreakInline br:
                    Add(runs, br.IsHard ? new MdRun("", LineBreak: true) : new MdRun(" ", bold, italic));
                    break;
                case EmphasisInline e:   // ** bold, * italic, *** both
                    Inlines(e, bold || e.DelimiterCount >= 2, italic || e.DelimiterCount % 2 == 1, runs);
                    break;
                case HtmlEntityInline entity:
                    Add(runs, new MdRun(entity.Transcoded.ToString(), bold, italic));
                    break;
                case AutolinkInline auto:
                    Add(runs, new MdRun(auto.Url, bold, italic));
                    break;
                case ContainerInline other:   // links (text only)
                    Inlines(other, bold, italic, runs);
                    break;
            }
        }
    }

    /// <summary>Appends, merging into the previous run when it has the same style.</summary>
    private static void Add(List<MdRun> runs, MdRun run)
    {
        if (run is { LineBreak: false, Code: false } && runs.Count > 0 && runs[^1] is { LineBreak: false, Code: false } last
            && last.Bold == run.Bold && last.Italic == run.Italic)
            runs[^1] = last with { Text = last.Text + run.Text };
        else
            runs.Add(run);
    }
}
