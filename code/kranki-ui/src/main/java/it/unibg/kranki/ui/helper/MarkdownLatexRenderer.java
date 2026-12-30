package it.unibg.kranki.ui.helper;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.commonmark.Extension;
import org.commonmark.ext.github.GitHubExtensions;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.CoreHtmlNodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlRenderer;

import javafx.concurrent.Worker;
import javafx.event.EventHandler;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.paint.Color;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;

/**
 * Stateless utility rendering GitHub-flavored Markdown and offline KaTeX LaTeX
 * formulas into themed HTML inside a JavaFX {@link WebView}.
 *
 * <p>
 * Supports both single-section views (question side during study) and
 * dual-section views (card editor preview and revealed study answers).
 *
 * <p>
 * Requirements: REQ-09.
 * </p>
 */
public final class MarkdownLatexRenderer {

    private static final Logger LOG = LogManager.getLogger(MarkdownLatexRenderer.class);

    private static final String INITIALIZED_KEY = "kranki.renderer.initialized";
    private static final String READY_KEY = "kranki.renderer.ready";
    private static final String PENDING_HTML_KEY = "kranki.renderer.pendingHtml";
    private static final String PENDING_SCROLL_KEY = "kranki.renderer.pendingScroll";

    private static final String SECTION_TOP_ID = "card-front-section";
    private static final String SECTION_BOTTOM_ID = "card-back-section";

    private static final char TOKEN_START = '\uE000';
    private static final char TOKEN_END = '\uE001';
    private static final String TOKEN_MARKER = "KM";

    private static final String SHELL_HTML_PATH = "/web/card-shell.html";
    private static final String INSTANCE_DIR_PREFIX = "instance-";
    private static final Color WEBVIEW_PAGE_FILL = Color.web("#101D33");

    private static final double MIN_ZOOM = 0.70;
    private static final double MAX_ZOOM = 2.00;
    private static final double DEFAULT_ZOOM = 1.00;
    private static final double KEY_ZOOM_STEP = 0.10;
    private static final double SCROLL_ZOOM_DIVISOR = 400.0;

    private static final List<Extension> GITHUB_EXTENSIONS = GitHubExtensions.create();
    private static final Parser MARKDOWN_PARSER = Parser.builder().extensions(GITHUB_EXTENSIONS).build();
    private static final HtmlRenderer HTML_RENDERER = HtmlRenderer.builder().extensions(GITHUB_EXTENSIONS)
            .escapeHtml(true).sanitizeUrls(true).softbreak("<br />\n")
            .nodeRendererFactory(MarkdownLatexRenderer::createCommentFilteringRenderer).build();

    private static Path processWebViewDataDir;

    private MarkdownLatexRenderer() {
        // utility class
    }

    /**
     * Converts GitHub-flavored Markdown with embedded {@code $...$} and
     * {@code $$...$$} LaTeX delimiters into a sanitized HTML fragment, preserving
     * math expressions verbatim for client-side KaTeX rendering.
     *
     * @param markdownSource raw Markdown/LaTeX source (may be {@code null} or
     *                       blank)
     * @return sanitized HTML fragment, or an empty string when input is blank
     */
    public static String renderToHtmlFragment(String markdownSource) {
        if (markdownSource == null || markdownSource.isBlank()) {
            return "";
        }
        List<String> mathBlocks = new ArrayList<>();
        String protectedText = protectMathBlocks(markdownSource, mathBlocks);
        Node document = MARKDOWN_PARSER.parse(protectedText);
        String renderedHtml = HTML_RENDERER.render(document);
        return mathBlocks.isEmpty() ? renderedHtml : restoreMathBlocks(renderedHtml, mathBlocks);
    }

    /**
     * Renders a single card side inside the target {@link WebView} without reveal
     * animation.
     *
     * @param webView           target WebView component
     * @param sectionLabel      localized section heading
     * @param markdownSource    raw Markdown/LaTeX content for the section
     * @param emptyFallbackText localized placeholder shown when the content is
     *                          blank
     */
    public static void renderSingleSide(WebView webView, String sectionLabel, String markdownSource,
            String emptyFallbackText) {
        renderSingleSide(webView, sectionLabel, markdownSource, emptyFallbackText, false);
    }

    /**
     * Renders a single card side inside the target {@link WebView} (e.g., the
     * question face before revealing the answer during a study session).
     *
     * @param webView           target WebView component
     * @param sectionLabel      localized section heading
     * @param markdownSource    raw Markdown/LaTeX content for the section
     * @param emptyFallbackText localized placeholder shown when the content is
     *                          blank
     * @param animateReveal     {@code true} to play a subtle fade-in on the
     *                          rendered section
     */
    public static void renderSingleSide(WebView webView, String sectionLabel, String markdownSource,
            String emptyFallbackText, boolean animateReveal) {
        Objects.requireNonNull(webView, "WebView must not be null");
        Objects.requireNonNull(sectionLabel, "Section label must not be null");
        Objects.requireNonNull(emptyFallbackText, "Empty fallback text must not be null");

        String bodyHtml = buildSectionHtml(SECTION_TOP_ID, sectionLabel, null, markdownSource, emptyFallbackText,
                animateReveal);
        renderBodyHtml(webView, bodyHtml, null);
    }

    /**
     * Renders two card sections separated by a divider inside the target
     * {@link WebView} without reveal animation.
     *
     * @param webView               target WebView component
     * @param topLabel              localized heading for the top section
     * @param topMarkdown           raw Markdown/LaTeX content for the top section
     * @param bottomLabel           localized heading for the bottom section
     * @param bottomMarkdown        raw Markdown/LaTeX content for the bottom
     *                              section
     * @param badgeText             optional badge displayed alongside the top
     *                              heading, or {@code null}
     * @param emptyFallbackText     localized placeholder for empty sections or when
     *                              both sides are blank
     * @param scrollToBottomSection {@code true} to scroll the bottom section into
     *                              view at its start, {@code false} to scroll to
     *                              the top
     */
    public static void renderTwoSides(WebView webView, String topLabel, String topMarkdown, String bottomLabel,
            String bottomMarkdown, String badgeText, String emptyFallbackText, boolean scrollToBottomSection) {
        renderTwoSides(webView, topLabel, topMarkdown, bottomLabel, bottomMarkdown, badgeText, emptyFallbackText,
                scrollToBottomSection, false);
    }

    /**
     * Renders two card sections separated by a divider inside the target
     * {@link WebView} (used for card editor previews and revealed study answers).
     *
     * @param webView               target WebView component
     * @param topLabel              localized heading for the top section
     * @param topMarkdown           raw Markdown/LaTeX content for the top section
     * @param bottomLabel           localized heading for the bottom section
     * @param bottomMarkdown        raw Markdown/LaTeX content for the bottom
     *                              section
     * @param badgeText             optional badge displayed alongside the top
     *                              heading, or {@code null}
     * @param emptyFallbackText     localized placeholder for empty sections or when
     *                              both sides are blank
     * @param scrollToBottomSection {@code true} to scroll the bottom section into
     *                              view at its start, {@code false} to scroll to
     *                              the top
     * @param animateBottomReveal   {@code true} to fade in the divider and bottom
     *                              answer section while keeping the top section
     *                              steady
     */
    public static void renderTwoSides(WebView webView, String topLabel, String topMarkdown, String bottomLabel,
            String bottomMarkdown, String badgeText, String emptyFallbackText, boolean scrollToBottomSection,
            boolean animateBottomReveal) {
        Objects.requireNonNull(webView, "WebView must not be null");
        Objects.requireNonNull(topLabel, "Top label must not be null");
        Objects.requireNonNull(bottomLabel, "Bottom label must not be null");
        Objects.requireNonNull(emptyFallbackText, "Empty fallback text must not be null");

        boolean topBlank = topMarkdown == null || topMarkdown.isBlank();
        boolean bottomBlank = bottomMarkdown == null || bottomMarkdown.isBlank();
        if (topBlank && bottomBlank) {
            String emptyState = "<div class=\"empty-preview\">" + escapeHtmlText(emptyFallbackText) + "</div>";
            renderBodyHtml(webView, emptyState, null);
            return;
        }

        StringBuilder body = new StringBuilder();
        body.append(buildSectionHtml(SECTION_TOP_ID, topLabel, badgeText, topMarkdown, emptyFallbackText, false));
        body.append(animateBottomReveal ? "<hr class=\"section-divider reveal-animate\" />"
                : "<hr class=\"section-divider\" />");
        body.append(buildSectionHtml(SECTION_BOTTOM_ID, bottomLabel, null, bottomMarkdown, emptyFallbackText,
                animateBottomReveal));

        String scrollTargetId = scrollToBottomSection ? SECTION_BOTTOM_ID : null;
        renderBodyHtml(webView, body.toString(), scrollTargetId);
    }

    /**
     * Builds the HTML markup for a single labeled card section.
     *
     * @param sectionId         DOM id assigned to the section wrapper
     * @param label             localized heading label
     * @param badgeText         optional pill badge text, or {@code null}
     * @param markdownSource    raw Markdown/LaTeX content
     * @param emptyFallbackText localized text rendered when content is blank
     * @param animateReveal     {@code true} to attach the reveal fade-in class
     * @return rendered HTML block for the section
     */
    private static String buildSectionHtml(String sectionId, String label, String badgeText, String markdownSource,
            String emptyFallbackText, boolean animateReveal) {
        StringBuilder section = new StringBuilder();
        section.append("<section id=\"").append(sectionId).append("\" class=\"card-section")
                .append(animateReveal ? " reveal-animate" : "").append("\">");
        section.append("<div class=\"section-header\">");
        section.append("<span class=\"section-label\">").append(escapeHtmlText(label)).append("</span>");
        if (badgeText != null && !badgeText.isBlank()) {
            section.append("<span class=\"card-badge\">").append(escapeHtmlText(badgeText)).append("</span>");
        }
        section.append("</div>");

        String fragment = renderToHtmlFragment(markdownSource);
        if (fragment.isBlank()) {
            section.append("<p class=\"empty-section\">").append(escapeHtmlText(emptyFallbackText)).append("</p>");
        } else {
            section.append("<div class=\"markdown-body\">").append(fragment).append("</div>");
        }
        section.append("</section>");
        return section.toString();
    }

    /**
     * Creates a node renderer that suppresses standalone or inline HTML comments
     * while preserving default escaped rendering for all other raw HTML tokens
     * (such as generic type syntax {@code List<String>}).
     *
     * @param context HTML renderer context supplied by CommonMark
     * @return comment-filtering {@link NodeRenderer}
     */
    private static NodeRenderer createCommentFilteringRenderer(HtmlNodeRendererContext context) {
        return new CoreHtmlNodeRenderer(context) {
            @Override
            public Set<Class<? extends Node>> getNodeTypes() {
                return Set.of(HtmlBlock.class, HtmlInline.class);
            }

            @Override
            public void visit(HtmlBlock htmlBlock) {
                if (!isHtmlComment(htmlBlock.getLiteral())) {
                    super.visit(htmlBlock);
                }
            }

            @Override
            public void visit(HtmlInline htmlInline) {
                if (!isHtmlComment(htmlInline.getLiteral())) {
                    super.visit(htmlInline);
                }
            }
        };
    }

    /**
     * Checks whether a raw HTML literal is a complete {@code <!-- ... -->} comment.
     *
     * @param literal raw HTML node content
     * @return {@code true} if the literal represents an HTML comment
     */
    private static boolean isHtmlComment(String literal) {
        if (literal == null) {
            return false;
        }
        String trimmed = literal.trim();
        return trimmed.length() >= 7 && trimmed.startsWith("<!--") && trimmed.endsWith("-->");
    }

    /**
     * Initializes the WebView shell once on first use or immediately updates the
     * active card body when already loaded.
     *
     * @param webView        target WebView
     * @param bodyHtml       complete inner HTML to display
     * @param scrollTargetId optional DOM element id to scroll to, or {@code null}
     */
    private static void renderBodyHtml(WebView webView, String bodyHtml, String scrollTargetId) {
        if (!Boolean.TRUE.equals(webView.getProperties().get(INITIALIZED_KEY))) {
            initializeShell(webView, bodyHtml, scrollTargetId);
            return;
        }
        if (!Boolean.TRUE.equals(webView.getProperties().get(READY_KEY))) {
            webView.getProperties().put(PENDING_HTML_KEY, bodyHtml);
            webView.getProperties().put(PENDING_SCROLL_KEY, scrollTargetId);
            return;
        }
        applyBodyHtml(webView, bodyHtml, scrollTargetId);
    }

    /**
     * Configures the WebView appearance and loads the static HTML/KaTeX shell from
     * the classpath once so relative CSS, JS, and font assets share the same
     * origin.
     *
     * @param webView        target WebView
     * @param initialBody    initial body HTML queued until the shell finishes
     *                       loading
     * @param scrollTargetId initial scroll target id, or {@code null}
     */
    private static void initializeShell(WebView webView, String initialBody, String scrollTargetId) {
        URL shellUrl = MarkdownLatexRenderer.class.getResource(SHELL_HTML_PATH);
        if (shellUrl == null) {
            throw new IllegalStateException("Card preview HTML shell not found: " + SHELL_HTML_PATH);
        }

        webView.getProperties().put(INITIALIZED_KEY, Boolean.TRUE);
        webView.getProperties().put(READY_KEY, Boolean.FALSE);
        webView.getProperties().put(PENDING_HTML_KEY, initialBody);
        webView.getProperties().put(PENDING_SCROLL_KEY, scrollTargetId);

        webView.setPageFill(WEBVIEW_PAGE_FILL);
        webView.setContextMenuEnabled(false);
        installZoomSupport(webView);

        WebEngine engine = webView.getEngine();
        File userDataDir = resolveProcessWebViewDataDir();
        if (userDataDir != null) {
            engine.setUserDataDirectory(userDataDir);
        }

        engine.setOnError(event -> LOG.error("WebEngine error while rendering card preview: {}", event.getMessage(),
                event.getException()));
        engine.getLoadWorker().exceptionProperty().addListener((_, _, error) -> {
            if (error != null) {
                LOG.error("Failed to load card preview HTML shell '{}'", SHELL_HTML_PATH, error);
            }
        });
        engine.getLoadWorker().stateProperty().addListener((_, _, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                onShellLoaded(webView, engine);
            }
        });
        engine.load(shellUrl.toExternalForm());
    }

    /**
     * Verifies KaTeX availability once the HTML shell finishes loading and flushes
     * any queued card body HTML.
     *
     * @param webView initialized WebView
     * @param engine  associated WebEngine
     */
    private static void onShellLoaded(WebView webView, WebEngine engine) {
        Object katexReady = engine
                .executeScript("typeof katex !== 'undefined' && typeof renderMathInElement === 'function'");
        if (!Boolean.TRUE.equals(katexReady)) {
            LOG.error("KaTeX assets did not initialize properly from '{}'", SHELL_HTML_PATH);
        }
        webView.getProperties().put(READY_KEY, Boolean.TRUE);
        Object pendingHtml = webView.getProperties().remove(PENDING_HTML_KEY);
        Object pendingScroll = webView.getProperties().remove(PENDING_SCROLL_KEY);
        if (pendingHtml != null) {
            applyBodyHtml(webView, pendingHtml.toString(), pendingScroll == null ? null : pendingScroll.toString());
        }
    }

    /**
     * Updates the loaded shell DOM via JavaScript without reloading KaTeX assets.
     *
     * @param webView        target initialized WebView
     * @param bodyHtml       inner HTML fragment for the card container
     * @param scrollTargetId optional DOM id to bring into view, or {@code null}
     */
    private static void applyBodyHtml(WebView webView, String bodyHtml, String scrollTargetId) {
        String scrollArg = scrollTargetId == null ? "null" : toJsStringLiteral(scrollTargetId);
        String script = "window.krankiRenderContent(" + toJsStringLiteral(bodyHtml) + ", " + scrollArg + ");";
        webView.getEngine().executeScript(script);
    }

    /**
     * Replaces {@code $...$} and {@code $$...$$} math expressions with opaque
     * tokens outside Markdown code fences and inline code spans.
     *
     * @param source     raw Markdown/LaTeX input
     * @param mathBlocks list collecting extracted math blocks in order
     * @return intermediate text safe to parse with CommonMark
     */
    private static String protectMathBlocks(String source, List<String> mathBlocks) {
        StringBuilder out = new StringBuilder(source.length());
        int index = 0;
        int length = source.length();
        while (index < length) {
            int fenceEnd = tryConsumeCodeFence(source, index, out);
            if (fenceEnd > index) {
                index = fenceEnd;
                continue;
            }
            char ch = source.charAt(index);
            if (ch == '\\' && index + 1 < length) {
                out.append(ch).append(source.charAt(index + 1));
                index += 2;
            } else if (ch == '`') {
                index = consumeInlineCodeSpan(source, index, out);
            } else if (ch == '$') {
                index = consumeMathOrLiteral(source, index, out, mathBlocks);
            } else {
                out.append(ch);
                index++;
            }
        }
        return out.toString();
    }

    /**
     * Detects a CommonMark fenced code block at a line boundary and copies it
     * verbatim to {@code out} so dollar signs inside code are never treated as
     * math.
     *
     * @param source    full Markdown source
     * @param lineStart current character offset
     * @param out       buffer receiving verbatim code block content
     * @return end offset after the fence block, or {@code lineStart} if none starts
     *         here
     */
    private static int tryConsumeCodeFence(String source, int lineStart, StringBuilder out) {
        if (lineStart > 0 && source.charAt(lineStart - 1) != '\n') {
            return lineStart;
        }
        int markerStart = skipUpToThreeSpaces(source, lineStart);
        int fenceLength = countOpeningFenceLength(source, markerStart);
        if (fenceLength < 3) {
            return lineStart;
        }
        char fenceChar = source.charAt(markerStart);
        int lineEnd = findLineEnd(source, markerStart + fenceLength);
        if (fenceChar == '`' && containsChar(source, markerStart + fenceLength, lineEnd, '`')) {
            return lineStart;
        }
        int blockEnd = findClosingFenceEnd(source, lineEnd, fenceChar, fenceLength);
        out.append(source, lineStart, blockEnd);
        return blockEnd;
    }

    /**
     * Advances past up to three leading space characters at the start of a line.
     *
     * @param source    input string
     * @param lineStart index of the first character on the line
     * @return offset after up to three spaces
     */
    private static int skipUpToThreeSpaces(String source, int lineStart) {
        int pos = lineStart;
        int limit = Math.min(source.length(), lineStart + 3);
        while (pos < limit && source.charAt(pos) == ' ') {
            pos++;
        }
        return pos;
    }

    /**
     * Counts consecutive {@code `} or {@code ~} characters forming a potential
     * fence opener.
     *
     * @param source input string
     * @param start  offset of the first non-indented character
     * @return number of identical fence characters (0 if the character is neither
     *         {@code `} nor {@code ~})
     */
    private static int countOpeningFenceLength(String source, int start) {
        if (start >= source.length()) {
            return 0;
        }
        char marker = source.charAt(start);
        if (marker != '`' && marker != '~') {
            return 0;
        }
        return countSameChar(source, start, marker);
    }

    /**
     * Scans forward line by line to locate the matching closing code fence, or
     * returns the end of input if the fence remains unclosed.
     *
     * @param source     input string
     * @param afterLine  index immediately following the opening fence line
     * @param fenceChar  fence marker character ({@code `} or {@code ~})
     * @param minMarkers minimum consecutive marker characters needed to close
     * @return index immediately after the closing fence line or end of input
     */
    private static int findClosingFenceEnd(String source, int afterLine, char fenceChar, int minMarkers) {
        int pos = afterLine;
        int length = source.length();
        while (pos < length) {
            int markerStart = skipUpToThreeSpaces(source, pos);
            int lineEnd = findLineEnd(source, markerStart);
            if (isClosingFenceLine(source, markerStart, lineEnd, fenceChar, minMarkers)) {
                return lineEnd;
            }
            pos = lineEnd;
        }
        return length;
    }

    /**
     * Checks whether the slice {@code [markerStart, lineEnd)} is a valid closing
     * fence line containing only trailing spaces or tabs after the markers.
     *
     * @param source      input string
     * @param markerStart offset after leading spaces
     * @param lineEnd     offset right after the line's trailing newline (or EOF)
     * @param fenceChar   expected fence character
     * @param minMarkers  minimum required marker count
     * @return {@code true} if the line closes the active code fence
     */
    private static boolean isClosingFenceLine(String source, int markerStart, int lineEnd, char fenceChar,
            int minMarkers) {
        if (markerStart >= lineEnd || source.charAt(markerStart) != fenceChar) {
            return false;
        }
        int runLength = countSameChar(source, markerStart, fenceChar);
        if (runLength < minMarkers) {
            return false;
        }
        for (int i = markerStart + runLength; i < lineEnd; i++) {
            char ch = source.charAt(i);
            if (ch != ' ' && ch != '\t' && ch != '\r' && ch != '\n') {
                return false;
            }
        }
        return true;
    }

    /**
     * Consumes a CommonMark inline code span verbatim so dollar signs inside inline
     * code remain untouched.
     *
     * @param source input string
     * @param start  index of the opening backtick
     * @param out    output buffer
     * @return index immediately after the consumed code span or literal backticks
     */
    private static int consumeInlineCodeSpan(String source, int start, StringBuilder out) {
        int openTicks = countSameChar(source, start, '`');
        int pos = start + openTicks;
        int length = source.length();
        while (pos < length) {
            if (source.charAt(pos) == '`') {
                int closeTicks = countSameChar(source, pos, '`');
                if (closeTicks == openTicks) {
                    int end = pos + closeTicks;
                    out.append(source, start, end);
                    return end;
                }
                pos += closeTicks;
            } else {
                pos++;
            }
        }
        out.append(source, start, start + openTicks);
        return start + openTicks;
    }

    /**
     * Attempts to parse either a display ({@code $$...$$}) or inline
     * ({@code $...$}) math expression starting at {@code start}, emitting a
     * placeholder token on success or copying literal dollar characters otherwise.
     *
     * @param source     input string
     * @param start      index of the opening {@code $}
     * @param out        output buffer
     * @param mathBlocks collected math blocks list
     * @return index immediately following the consumed math expression or literal
     */
    private static int consumeMathOrLiteral(String source, int start, StringBuilder out, List<String> mathBlocks) {
        if (start + 1 < source.length() && source.charAt(start + 1) == '$') {
            int closeEnd = findClosingDisplayMath(source, start + 2);
            if (closeEnd > start + 2) {
                appendMathToken(source.substring(start, closeEnd), out, mathBlocks);
                return closeEnd;
            }
            out.append("$$");
            return start + 2;
        }

        if (start + 1 < source.length() && !Character.isWhitespace(source.charAt(start + 1))) {
            int closeIndex = findClosingInlineMath(source, start + 1);
            if (closeIndex > start) {
                appendMathToken(source.substring(start, closeIndex + 1), out, mathBlocks);
                return closeIndex + 1;
            }
        }
        out.append('$');
        return start + 1;
    }

    /**
     * Searches forward for an unescaped closing {@code $$} delimiter.
     *
     * @param source input string
     * @param start  index immediately after opening {@code $$}
     * @return index right after the closing {@code $$}, or {@code -1} if unclosed
     */
    private static int findClosingDisplayMath(String source, int start) {
        int limit = source.length() - 1;
        for (int i = start; i < limit; i++) {
            if (source.charAt(i) == '$' && source.charAt(i + 1) == '$' && !isEscaped(source, i)) {
                return i + 2;
            }
        }
        return -1;
    }

    /**
     * Searches along the current line for a valid closing single {@code $} inline
     * math delimiter, rejecting whitespace-adjacent and currency-like occurrences.
     *
     * @param source input string
     * @param start  index immediately after opening {@code $}
     * @return index of the closing {@code $}, or {@code -1} if unclosed
     */
    private static int findClosingInlineMath(String source, int start) {
        int length = source.length();
        for (int i = start; i < length; i++) {
            char ch = source.charAt(i);
            if (ch == '\n' || ch == '\r') {
                return -1;
            }
            if (ch == '$' && !isEscaped(source, i) && isValidInlineClose(source, i)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Checks that a candidate closing {@code $} is neither preceded by whitespace
     * nor immediately followed by a digit (preventing currency spans such as
     * {@code $5 ... $10}).
     *
     * @param source     input string
     * @param closeIndex candidate index of closing {@code $}
     * @return {@code true} if the position is a valid inline math terminator
     */
    private static boolean isValidInlineClose(String source, int closeIndex) {
        if (Character.isWhitespace(source.charAt(closeIndex - 1))) {
            return false;
        }
        return closeIndex + 1 >= source.length() || !Character.isDigit(source.charAt(closeIndex + 1));
    }

    /**
     * Stores an extracted math expression and writes its placeholder token to
     * {@code out}.
     *
     * @param expression raw math delimiter expression
     * @param out        protected Markdown buffer
     * @param mathBlocks list receiving the stored expression
     */
    private static void appendMathToken(String expression, StringBuilder out, List<String> mathBlocks) {
        int tokenIndex = mathBlocks.size();
        mathBlocks.add(expression);
        out.append(TOKEN_START).append(TOKEN_MARKER).append(tokenIndex).append(TOKEN_END);
    }

    /**
     * Restores all protected math tokens back into the rendered HTML fragment with
     * minimal HTML text escaping ({@code &}, {@code <}, {@code >}).
     *
     * @param html       rendered HTML containing placeholder tokens
     * @param mathBlocks collected math expressions indexed by token id
     * @return HTML ready for KaTeX auto-rendering
     */
    private static String restoreMathBlocks(String html, List<String> mathBlocks) {
        StringBuilder restored = new StringBuilder(html.length() + 64);
        int cursor = 0;
        int start = html.indexOf(TOKEN_START);
        while (start >= 0) {
            int end = html.indexOf(TOKEN_END, start + 1);
            if (end < 0) {
                break;
            }
            int tokenIndex = parseTokenIndex(html, start + 1, end);
            if (tokenIndex >= 0 && tokenIndex < mathBlocks.size()) {
                restored.append(html, cursor, start);
                restored.append(escapeHtmlText(mathBlocks.get(tokenIndex)));
                cursor = end + 1;
            } else {
                restored.append(html, cursor, start + 1);
                cursor = start + 1;
            }
            start = html.indexOf(TOKEN_START, cursor);
        }
        restored.append(html, cursor, html.length());
        return restored.toString();
    }

    /**
     * Parses the numeric identifier inside a placeholder token slice.
     *
     * @param html  rendered HTML string
     * @param start index right after {@link #TOKEN_START}
     * @param end   index of {@link #TOKEN_END}
     * @return non-negative token index, or {@code -1} if malformed
     */
    private static int parseTokenIndex(String html, int start, int end) {
        if (!html.startsWith(TOKEN_MARKER, start)) {
            return -1;
        }
        String digits = html.substring(start + TOKEN_MARKER.length(), end);
        if (digits.isEmpty()) {
            return -1;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException _) {
            return -1;
        }
    }

    /**
     * Checks whether the character at {@code index} is preceded by an odd number of
     * backslashes.
     *
     * @param source input string
     * @param index  target character index
     * @return {@code true} if backslash-escaped
     */
    private static boolean isEscaped(String source, int index) {
        int backslashes = 0;
        int cursor = index - 1;
        while (cursor >= 0 && source.charAt(cursor) == '\\') {
            backslashes++;
            cursor--;
        }
        return (backslashes & 1) == 1;
    }

    /**
     * Counts consecutive occurrences of {@code target} starting at {@code start}.
     *
     * @param source input string
     * @param start  starting index
     * @param target character to count
     * @return length of the contiguous run
     */
    private static int countSameChar(String source, int start, char target) {
        int pos = start;
        int length = source.length();
        while (pos < length && source.charAt(pos) == target) {
            pos++;
        }
        return pos - start;
    }

    /**
     * Finds the offset immediately after the next {@code '\n'}, or the end of the
     * string if no newline follows.
     *
     * @param source input string
     * @param start  starting index
     * @return offset after newline or {@code source.length()}
     */
    private static int findLineEnd(String source, int start) {
        int newline = source.indexOf('\n', start);
        return newline < 0 ? source.length() : newline + 1;
    }

    /**
     * Checks whether {@code target} appears within {@code [start, end)}.
     *
     * @param source input string
     * @param start  inclusive lower bound
     * @param end    exclusive upper bound
     * @param target character to search for
     * @return {@code true} if present in range
     */
    private static boolean containsChar(String source, int start, int end, char target) {
        for (int i = start; i < end; i++) {
            if (source.charAt(i) == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * Escapes HTML-significant characters in plain text or math blocks injected
     * into HTML markup.
     *
     * @param text raw text value
     * @return escaped HTML-safe string
     */
    private static String escapeHtmlText(String text) {
        StringBuilder escaped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '&') {
                escaped.append("&amp;");
            } else if (ch == '<') {
                escaped.append("&lt;");
            } else if (ch == '>') {
                escaped.append("&gt;");
            } else {
                escaped.append(ch);
            }
        }
        return escaped.toString();
    }

    /**
     * Serializes a Java string into a double-quoted JavaScript string literal safe
     * to pass to {@link WebEngine#executeScript(String)}.
     *
     * @param value string value to encode
     * @return quoted JavaScript literal
     */
    private static String toJsStringLiteral(String value) {
        StringBuilder literal = new StringBuilder(value.length() + 16);
        literal.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
            case '\\' -> literal.append("\\\\");
            case '"' -> literal.append("\\\"");
            case '\n' -> literal.append("\\n");
            case '\r' -> literal.append("\\r");
            case '<' -> literal.append("\\u003C");
            case '\u2028' -> literal.append("\\u2028");
            case '\u2029' -> literal.append("\\u2029");
            default -> literal.append(ch);
            }
        }
        literal.append('"');
        return literal.toString();
    }

    /**
     * Lazily creates and returns a per-JVM-process directory under the user's
     * private {@code .kranki/webview} folder so multiple simultaneous application
     * instances do not contend on the default shared directory lock, while cleaning
     * up stale directories left behind by terminated runs.
     *
     * @return writable per-process directory, or {@code null} if creation fails
     */
    private static synchronized File resolveProcessWebViewDataDir() {
        if (processWebViewDataDir != null && Files.isDirectory(processWebViewDataDir)) {
            return processWebViewDataDir.toFile();
        }
        String userHome = System.getProperty("user.home");
        if (userHome == null || userHome.isBlank()) {
            return null;
        }
        try {
            Path webviewRoot = Path.of(userHome, ".kranki", "webview");
            Path instanceDir = webviewRoot.resolve(INSTANCE_DIR_PREFIX + ProcessHandle.current().pid());
            Files.createDirectories(instanceDir);
            cleanupStaleWebViewDirs(webviewRoot, instanceDir);
            processWebViewDataDir = instanceDir;
            Runtime.getRuntime()
                    .addShutdownHook(new Thread(() -> deleteDirectoryQuietly(instanceDir), "kranki-webview-cleanup"));
            return instanceDir.toFile();
        } catch (IOException e) {
            LOG.warn("Unable to create isolated WebView user-data directory; using JavaFX default", e);
            return null;
        }
    }

    /**
     * Removes stale {@code instance-<pid>} directories left behind by previous
     * terminated JVM runs while skipping the current process and any live sibling
     * instances.
     *
     * @param parentDir          shared {@code .kranki/webview} parent directory
     * @param currentInstanceDir active directory belonging to this JVM process
     */
    private static void cleanupStaleWebViewDirs(Path parentDir, Path currentInstanceDir) {
        try (Stream<Path> entries = Files.list(parentDir)) {
            entries.filter(Files::isDirectory).filter(dir -> isStaleInstanceDirectory(dir, currentInstanceDir))
                    .forEach(MarkdownLatexRenderer::deleteDirectoryQuietly);
        } catch (IOException e) {
            LOG.debug("Unable to scan stale WebView directories in '{}'", parentDir, e);
        }
    }

    /**
     * Checks whether {@code dir} belongs to a terminated application instance and
     * can be safely removed.
     *
     * @param dir                candidate subdirectory under
     *                           {@code .kranki/webview}
     * @param currentInstanceDir active directory belonging to this JVM process
     * @return {@code true} only for {@code instance-<pid>} folders whose owning
     *         process is no longer alive
     */
    private static boolean isStaleInstanceDirectory(Path dir, Path currentInstanceDir) {
        if (dir.equals(currentInstanceDir)) {
            return false;
        }
        String name = dir.getFileName().toString();
        if (!name.startsWith(INSTANCE_DIR_PREFIX)) {
            return false;
        }
        try {
            long pid = Long.parseLong(name.substring(INSTANCE_DIR_PREFIX.length()));
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).isEmpty();
        } catch (NumberFormatException _) {
            return false;
        }
    }

    /**
     * Best-effort recursive deletion of the temporary WebView user-data directory
     * at JVM shutdown.
     *
     * @param root directory to remove
     */
    private static void deleteDirectoryQuietly(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    LOG.debug("Skipping locked temporary WebView file '{}'", path, e);
                }
            });
        } catch (IOException e) {
            LOG.debug("Unable to clean up temporary WebView directory '{}'", root, e);
        }
    }

    /**
     * Attaches session-scoped zoom controls to {@code webView} supporting both
     * {@code Ctrl/Cmd + Scroll} and {@code Ctrl/Cmd + +/-/0} shortcuts while the
     * WebView is visibly attached to a scene.
     *
     * @param webView target WebView component
     */
    private static void installZoomSupport(WebView webView) {
        webView.addEventFilter(ScrollEvent.SCROLL, event -> handleZoomScroll(webView, event));

        EventHandler<KeyEvent> keyFilter = event -> handleZoomKey(webView, event);
        if (webView.getScene() != null) {
            webView.getScene().addEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
        }
        webView.sceneProperty().addListener((_, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
            if (newScene != null) {
                newScene.addEventFilter(KeyEvent.KEY_PRESSED, keyFilter);
            }
        });
    }

    /**
     * Applies smooth zoom adjustments when scrolling with the platform shortcut
     * modifier held down.
     *
     * @param webView target WebView component
     * @param event   intercepted scroll event
     */
    private static void handleZoomScroll(WebView webView, ScrollEvent event) {
        if (!event.isShortcutDown() || event.getDeltaY() == 0.0) {
            return;
        }
        double delta = Math.clamp(event.getDeltaY() / SCROLL_ZOOM_DIVISOR, -0.20, 0.20);
        adjustZoom(webView, delta, false);
        event.consume();
    }

    /**
     * Applies keyboard zoom shortcuts ({@code Ctrl/Cmd + +}, {@code -}, {@code 0})
     * across international layouts when {@code webView} and its ancestors are
     * visible.
     *
     * @param webView target WebView component
     * @param event   intercepted key-pressed event
     */
    private static void handleZoomKey(WebView webView, KeyEvent event) {
        if (!event.isShortcutDown() || event.isAltDown() || !isEffectivelyVisible(webView)) {
            return;
        }
        KeyCode code = event.getCode();
        String text = event.getText();
        if (code == KeyCode.PLUS || code == KeyCode.EQUALS || code == KeyCode.ADD || "+".equals(text)) {
            adjustZoom(webView, KEY_ZOOM_STEP, true);
            event.consume();
        } else if (code == KeyCode.MINUS || code == KeyCode.SUBTRACT || "-".equals(text)) {
            adjustZoom(webView, -KEY_ZOOM_STEP, true);
            event.consume();
        } else if (code == KeyCode.DIGIT0 || code == KeyCode.NUMPAD0 || "0".equals(text)) {
            webView.setZoom(DEFAULT_ZOOM);
            event.consume();
        }
    }

    /**
     * Updates the WebView zoom factor within {@code [MIN_ZOOM, MAX_ZOOM]}.
     *
     * @param webView     target WebView component
     * @param delta       zoom delta to add
     * @param snapToTenth {@code true} to snap keyboard increments to multiples of
     *                    {@code 0.1}
     */
    private static void adjustZoom(WebView webView, double delta, boolean snapToTenth) {
        double nextZoom = Math.clamp(webView.getZoom() + delta, MIN_ZOOM, MAX_ZOOM);
        if (snapToTenth) {
            nextZoom = Math.round(nextZoom * 10.0) / 10.0;
        }
        webView.setZoom(nextZoom);
    }

    /**
     * Checks whether {@code node} and all of its scene-graph ancestors are visible,
     * preventing keyboard zoom shortcuts from firing while a preview pane is
     * hidden.
     *
     * @param node target node to inspect
     * @return {@code true} if the node and every ancestor are visible
     */
    private static boolean isEffectivelyVisible(javafx.scene.Node node) {
        for (javafx.scene.Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
        }
        return true;
    }
}
