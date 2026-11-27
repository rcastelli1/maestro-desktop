package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.BoardCard;

import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.IOException;
import java.io.StringReader;

/** Keeps formatted card descriptions readable to agents and older workspaces. */
public final class RichTextContent {
    private RichTextContent() { }

    public static String editorHtml(BoardCard card) {
        if (card != null && !card.descriptionHtml.isBlank()) return card.descriptionHtml;
        String plain = card == null ? "" : card.description;
        return "<html><body style=\"background:#252525;color:#ededeb;font-family:Arial,sans-serif;\">"
                + escape(plain).replace("\n", "<br>") + "</body></html>";
    }

    public static String plainText(String html) {
        if (html == null || html.isBlank()) return "";
        StringBuilder result = new StringBuilder();
        try {
            new ParserDelegator().parse(new StringReader(html), new HTMLEditorKit.ParserCallback() {
                @Override public void handleText(char[] text, int position) {
                    result.append(text);
                }

                @Override public void handleStartTag(HTML.Tag tag, javax.swing.text.MutableAttributeSet attributes,
                                                     int position) {
                    if (tag == HTML.Tag.P || tag == HTML.Tag.DIV || tag == HTML.Tag.LI) lineBreak(result);
                    if (tag == HTML.Tag.LI) result.append("• ");
                }

                @Override public void handleSimpleTag(HTML.Tag tag, javax.swing.text.MutableAttributeSet attributes,
                                                      int position) {
                    if (tag == HTML.Tag.BR || tag == HTML.Tag.HR) lineBreak(result);
                }

                @Override public void handleEndTag(HTML.Tag tag, int position) {
                    if (tag == HTML.Tag.P || tag == HTML.Tag.DIV || tag == HTML.Tag.LI
                            || tag == HTML.Tag.H1 || tag == HTML.Tag.H2 || tag == HTML.Tag.H3)
                        lineBreak(result);
                }
            }, true);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return result.toString().strip();
    }

    private static void lineBreak(StringBuilder result) {
        if (!result.isEmpty() && result.charAt(result.length() - 1) != '\n') result.append('\n');
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
