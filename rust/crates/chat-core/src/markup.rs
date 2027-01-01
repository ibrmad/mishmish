use crate::models::{SpanKind, StyledSpan};

/// Fast, allocation-conscious Matrix HTML (`org.matrix.custom.html`) parser.
///
/// Designed specifically to run off the mobile UI thread:
/// - Handles Matrix spec formatting tags (`<b>`/`<strong>`, `<i>`/`<em>`, `<del>`/`<s>`,
///   `<code>`, `<pre>`, `<blockquote>`, `<a href>`, `<span data-mx-spoiler>`, `<br>`).
/// - Explicitly strips unsafe tags (`<script>`, `<style>`, `<iframe>`) and rejects unsafe URL schemes
///   (`javascript:`, `data:`) so malicious federated messages can never exploit link handlers.
type StyleStackEntry = (String, Option<(SpanKind, Option<String>)>);

pub fn parse_matrix_html(html: &str) -> Vec<StyledSpan> {
    let mut out: Vec<StyledSpan> = Vec::new();
    // Track (tag_name, optional_style) so closing unknown/unclassified tags (e.g. plain <span>)
    // never pop an outer style such as <span data-mx-spoiler>.
    let mut style_stack: Vec<StyleStackEntry> = Vec::new();
    let mut current_text = String::new();
    let mut skip_depth: usize = 0;

    let bytes = html.as_bytes();
    let mut idx = 0;
    let mut no_more_gt = false;

    while idx < bytes.len() {
        if bytes[idx] == b'<' && !no_more_gt {
            if let Some(close_rel) = html[idx..].find('>') {
                let raw_tag = &html[idx + 1..idx + close_rel];
                let trimmed = raw_tag.trim();
                idx += close_rel + 1;

                if trimmed.is_empty() || trimmed.starts_with('!') {
                    continue;
                }

                let is_closing = trimmed.starts_with('/');
                let is_self_closing = trimmed.ends_with('/');
                let tag_body = trimmed.trim_start_matches('/').trim_end_matches('/').trim();
                let tag_name = tag_body
                    .split_whitespace()
                    .next()
                    .unwrap_or("")
                    .to_ascii_lowercase();

                if matches!(tag_name.as_str(), "script" | "style" | "iframe" | "object") {
                    if is_closing {
                        skip_depth = skip_depth.saturating_sub(1);
                    } else if !is_self_closing {
                        skip_depth = skip_depth.saturating_add(1);
                    }
                    continue;
                }

                if skip_depth > 0 {
                    continue;
                }

                if tag_name == "br" {
                    current_text.push('\n');
                    continue;
                }

                if tag_name == "p" {
                    if is_closing && !current_text.ends_with('\n') && !current_text.is_empty() {
                        current_text.push('\n');
                    }
                    continue;
                }

                if is_closing {
                    if let Some(match_pos) = style_stack
                        .iter()
                        .rposition(|(open_name, _)| open_name == &tag_name)
                    {
                        flush_span(&mut out, &mut current_text, &style_stack);
                        style_stack.truncate(match_pos);
                    }
                } else if !is_self_closing && !tag_name.is_empty() {
                    let style = classify_open_tag(&tag_name, tag_body);
                    if style.is_some() {
                        flush_span(&mut out, &mut current_text, &style_stack);
                    }
                    // Bound stack depth against deeply nested adversarial HTML
                    if style_stack.len() < 128 {
                        style_stack.push((tag_name, style));
                    }
                }
                continue;
            }
            no_more_gt = true;
        }

        if skip_depth > 0 {
            idx += 1;
            continue;
        }

        if bytes[idx] == b'&'
            && let Some((decoded, consumed)) = decode_html_entity(&html[idx..])
        {
            current_text.push_str(decoded);
            idx += consumed;
            continue;
        }

        if let Some(ch) = html[idx..].chars().next() {
            current_text.push(ch);
            idx += ch.len_utf8();
        } else {
            break;
        }
    }

    flush_span(&mut out, &mut current_text, &style_stack);
    out
}

/// Escapes HTML special characters for safe embedding inside Matrix `org.matrix.custom.html`.
pub fn escape_html(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&#39;"),
            _ => out.push(ch),
        }
    }
    out
}

/// Replaces `||spoiler||` spans outside fenced/inline code with collision-free placeholder tokens
/// so `CommonMark` can render surrounding Markdown cleanly before `<span data-mx-spoiler>` injection.
pub fn extract_spoiler_placeholders(input: &str) -> (String, String, Vec<String>) {
    if !input.contains("||") {
        return (input.to_string(), String::new(), Vec::new());
    }

    let mut prefix = String::from("MISHMISHSPOILER");
    while input.contains(&prefix) {
        prefix.push('X');
    }

    let bytes = input.as_bytes();
    let mut out = String::with_capacity(input.len());
    let mut spoilers = Vec::new();
    let mut idx = 0;
    let mut in_fenced_code = false;
    let mut inline_code_ticks: usize = 0;

    while idx < bytes.len() {
        // Track fenced code blocks (```) at line boundaries or anywhere when not in inline code
        if inline_code_ticks == 0 && bytes[idx..].starts_with(b"```") {
            in_fenced_code = !in_fenced_code;
            out.push_str("```");
            idx += 3;
            continue;
        }

        // Track inline code backtick runs outside fenced code blocks
        if !in_fenced_code && bytes[idx] == b'`' {
            let start = idx;
            while idx < bytes.len() && bytes[idx] == b'`' {
                idx += 1;
            }
            let count = idx - start;
            if inline_code_ticks == 0 {
                inline_code_ticks = count;
            } else if inline_code_ticks == count {
                inline_code_ticks = 0;
            }
            out.push_str(&input[start..idx]);
            continue;
        }

        if !in_fenced_code && inline_code_ticks == 0 && bytes[idx..].starts_with(b"||") {
            let content_start = idx + 2;
            if let Some(rel_end) = find_spoiler_close(&input[content_start..]) {
                let inner = &input[content_start..content_start + rel_end];
                if !inner.trim().is_empty() && !inner.contains("\n\n") {
                    let token_idx = spoilers.len();
                    spoilers.push(inner.to_string());
                    out.push_str(&prefix);
                    out.push_str(&token_idx.to_string());
                    out.push_str("END");
                    idx = content_start + rel_end + 2;
                    continue;
                }
            }
            out.push_str("||");
            idx += 2;
            continue;
        }

        if let Some(ch) = input[idx..].chars().next() {
            out.push(ch);
            idx += ch.len_utf8();
        } else {
            break;
        }
    }

    (out, prefix, spoilers)
}

fn find_spoiler_close(rest: &str) -> Option<usize> {
    let bytes = rest.as_bytes();
    let mut idx = 0;
    let mut inline_ticks: usize = 0;
    while idx < bytes.len() {
        if bytes[idx] == b'`' {
            let start = idx;
            while idx < bytes.len() && bytes[idx] == b'`' {
                idx += 1;
            }
            let count = idx - start;
            if inline_ticks == 0 {
                inline_ticks = count;
            } else if inline_ticks == count {
                inline_ticks = 0;
            }
            continue;
        }
        if inline_ticks == 0 && bytes[idx..].starts_with(b"||") {
            return Some(idx);
        }
        if let Some(ch) = rest[idx..].chars().next() {
            idx += ch.len_utf8();
        } else {
            break;
        }
    }
    None
}

/// Replaces spoiler placeholder tokens inside rendered HTML with `<span data-mx-spoiler>…</span>`.
/// Only injects HTML tags inside text nodes; if a placeholder landed inside an HTML tag/attribute
/// (e.g. a Markdown link destination containing `||...||`), restores the escaped literal `||...||`
/// text instead so the surrounding tag is never corrupted.
pub fn inject_spoiler_spans(
    html: &str,
    prefix: &str,
    raw_spoilers: &[String],
    rendered_spoilers: &[String],
) -> String {
    if prefix.is_empty() || rendered_spoilers.is_empty() {
        return html.to_string();
    }
    let prefix_bytes = prefix.as_bytes();
    let bytes = html.as_bytes();
    let mut out = String::with_capacity(html.len() + rendered_spoilers.len() * 32);
    let mut idx = 0;
    let mut in_tag = false;
    let mut attr_quote: Option<u8> = None;

    while idx < bytes.len() {
        if bytes[idx..].starts_with(prefix_bytes) {
            let num_start = idx + prefix_bytes.len();
            let mut num_end = num_start;
            while num_end < bytes.len() && bytes[num_end].is_ascii_digit() {
                num_end += 1;
            }
            if num_end > num_start
                && bytes[num_end..].starts_with(b"END")
                && let Ok(token_idx) = html[num_start..num_end].parse::<usize>()
                && let Some(inner_html) = rendered_spoilers.get(token_idx)
            {
                if in_tag {
                    let literal = raw_spoilers
                        .get(token_idx)
                        .map_or_else(|| inner_html.clone(), |raw| escape_html(raw));
                    out.push_str("||");
                    out.push_str(&literal);
                    out.push_str("||");
                } else {
                    out.push_str("<span data-mx-spoiler>");
                    out.push_str(inner_html);
                    out.push_str("</span>");
                }
                idx = num_end + 3;
                continue;
            }
        }

        let b = bytes[idx];
        if in_tag {
            if let Some(q) = attr_quote {
                if b == q {
                    attr_quote = None;
                }
            } else if b == b'"' || b == b'\'' {
                attr_quote = Some(b);
            } else if b == b'>' {
                in_tag = false;
            }
        } else if b == b'<' {
            in_tag = true;
            attr_quote = None;
        }

        if let Some(ch) = html[idx..].chars().next() {
            out.push(ch);
            idx += ch.len_utf8();
        } else {
            break;
        }
    }

    out
}

fn classify_open_tag(tag_name: &str, tag_body: &str) -> Option<(SpanKind, Option<String>)> {
    match tag_name {
        "b" | "strong" => Some((SpanKind::Bold, None)),
        "i" | "em" => Some((SpanKind::Italic, None)),
        "del" | "s" | "strike" => Some((SpanKind::Strikethrough, None)),
        "code" => Some((SpanKind::InlineCode, None)),
        "pre" => Some((SpanKind::CodeBlock, None)),
        "blockquote" => Some((SpanKind::BlockQuote, None)),
        "span" => {
            if tag_body.to_ascii_lowercase().contains("data-mx-spoiler") {
                Some((SpanKind::Spoiler, None))
            } else {
                None
            }
        }
        "a" => {
            let href = extract_attr(tag_body, "href").and_then(|s| sanitize_href(&s));
            let is_mention = href
                .as_deref()
                .is_some_and(|u| u.starts_with("https://matrix.to/#/@"));
            Some((
                if is_mention {
                    SpanKind::UserMention
                } else {
                    SpanKind::Link
                },
                href,
            ))
        }
        _ => None,
    }
}

fn extract_attr(tag_body: &str, attr: &str) -> Option<String> {
    let lower = tag_body.to_ascii_lowercase();
    let needle = format!("{attr}=");
    let pos = lower.find(&needle)?;
    let rest = tag_body[pos + needle.len()..].trim_start();
    let quote = rest.as_bytes().first().copied()?;
    if quote == b'"' || quote == b'\'' {
        let rest_inner = &rest[1..];
        let end = rest_inner.find(quote as char)?;
        Some(rest_inner[..end].to_string())
    } else {
        let end = rest
            .find(|c: char| c.is_whitespace() || c == '>')
            .unwrap_or(rest.len());
        Some(rest[..end].to_string())
    }
}

fn sanitize_href(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    let lower = trimmed.to_ascii_lowercase();
    if lower.starts_with("https://")
        || lower.starts_with("http://")
        || lower.starts_with("mailto:")
        || lower.starts_with("matrix:")
    {
        Some(trimmed.to_string())
    } else {
        None
    }
}

fn decode_html_entity(input: &str) -> Option<(&'static str, usize)> {
    const ENTITIES: &[(&str, &str)] = &[
        ("&amp;", "&"),
        ("&lt;", "<"),
        ("&gt;", ">"),
        ("&quot;", "\""),
        ("&#39;", "'"),
        ("&apos;", "'"),
        ("&nbsp;", " "),
    ];
    for (pat, rep) in ENTITIES {
        if input.starts_with(pat) {
            return Some((rep, pat.len()));
        }
    }
    None
}

fn flush_span(
    out: &mut Vec<StyledSpan>,
    current: &mut String,
    stack: &[StyleStackEntry],
) {
    if current.is_empty() {
        return;
    }
    // Spoiler ancestor always dominates inner formatting/links so hidden text & URLs never leak.
    let has_spoiler_ancestor = stack
        .iter()
        .any(|(_, style)| matches!(style, Some((SpanKind::Spoiler, _))));
    let (kind, href) = if has_spoiler_ancestor {
        (SpanKind::Spoiler, None)
    } else {
        stack
            .iter()
            .rev()
            .find_map(|(_, style)| style.clone())
            .unwrap_or((SpanKind::Plain, None))
    };
    out.push(StyledSpan {
        text: std::mem::take(current),
        kind,
        href,
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_spoilers_bold_and_mentions() {
        let html = r#"Hello <b>world</b> <span data-mx-spoiler>secret</span> <a href="https://matrix.to/#/@alice:example.com">Alice</a>"#;
        let spans = parse_matrix_html(html);
        assert!(spans.iter().any(|s| s.kind == SpanKind::Bold && s.text == "world"));
        assert!(spans.iter().any(|s| s.kind == SpanKind::Spoiler && s.text == "secret"));
        assert!(spans.iter().any(|s| s.kind == SpanKind::UserMention && s.text == "Alice"));
    }

    #[test]
    fn strips_scripts_and_javascript_urls() {
        let html = r#"Hi<script>alert(1)</script><a href="javascript:alert(2)">click</a>"#;
        let spans = parse_matrix_html(html);
        assert!(!spans.iter().any(|s| s.text.contains("alert")));
        let link = spans.iter().find(|s| s.text == "click");
        assert!(link.is_some());
        assert_eq!(link.and_then(|s| s.href.as_deref()), None);
    }

    #[test]
    fn handles_many_unmatched_open_brackets_in_linear_time() {
        let adversarial = "<".repeat(50_000);
        let start = std::time::Instant::now();
        let spans = parse_matrix_html(&adversarial);
        assert!(
            start.elapsed() < std::time::Duration::from_secs(1),
            "HTML parser took too long on unmatched '<' input: {:?}",
            start.elapsed()
        );
        assert_eq!(spans.len(), 1);
        assert_eq!(spans[0].text.len(), 50_000);
    }

    #[test]
    fn extracts_and_injects_spoilers_respecting_code_and_escaping() {
        let src = "Check `||not spoiler||` and ||secret <tag> & stuff||!\n```\n||fenced||\n```\nAnd ||two||";
        let (with_tokens, prefix, spoilers) = extract_spoiler_placeholders(src);
        assert_eq!(spoilers, vec!["secret <tag> & stuff", "two"]);
        assert!(with_tokens.contains("`||not spoiler||`"));
        assert!(with_tokens.contains("||fenced||"));

        let escaped_outer = escape_html(&with_tokens);
        let escaped_spoilers: Vec<String> = spoilers.iter().map(|s| escape_html(s)).collect();
        let html = inject_spoiler_spans(&escaped_outer, &prefix, &spoilers, &escaped_spoilers);
        assert!(html.contains("<span data-mx-spoiler>secret &lt;tag&gt; &amp; stuff</span>"));
        assert!(html.contains("<span data-mx-spoiler>two</span>"));

        let parsed = parse_matrix_html(&html);
        assert!(
            parsed
                .iter()
                .any(|s| s.kind == SpanKind::Spoiler && s.text == "secret <tag> & stuff")
        );
        assert!(
            parsed
                .iter()
                .any(|s| s.kind == SpanKind::Spoiler && s.text == "two")
        );
    }

    #[test]
    fn spoiler_placeholder_avoids_literal_collisions_and_unmatched_markers() {
        let src = "MISHMISHSPOILER0END ||real|| and ||unclosed";
        let (with_tokens, prefix, spoilers) = extract_spoiler_placeholders(src);
        assert_ne!(prefix, "MISHMISHSPOILER");
        assert_eq!(spoilers, vec!["real"]);
        let html = inject_spoiler_spans(&escape_html(&with_tokens), &prefix, &spoilers, &spoilers);
        assert!(html.contains("MISHMISHSPOILER0END <span data-mx-spoiler>real</span> and ||unclosed"));
    }

    #[test]
    fn nested_tags_and_plain_spans_inside_spoiler_stay_masked() {
        let html = r#"<span data-mx-spoiler>see <a href="https://secret.example/x">link</a> and <span>inner</span> tail</span> after"#;
        let spans = parse_matrix_html(html);
        // Nothing inside the spoiler may escape as Link or Plain
        assert!(!spans.iter().any(|s| s.kind == SpanKind::Link));
        assert!(spans.iter().any(|s| s.kind == SpanKind::Spoiler && s.text.contains("link")));
        assert!(spans.iter().any(|s| s.kind == SpanKind::Spoiler && s.text.contains("tail")));
        assert!(spans.iter().any(|s| s.kind == SpanKind::Plain && s.text.trim() == "after"));
    }

    #[test]
    fn inject_spoiler_spans_does_not_corrupt_html_attributes() {
        let raw = vec!["secret".to_string()];
        let rendered = vec!["secret".to_string()];
        let input = r#"<a href="https://example.com/aMISHMISHSPOILER0ENDc">MISHMISHSPOILER0END</a>"#;
        let out = inject_spoiler_spans(input, "MISHMISHSPOILER", &raw, &rendered);
        assert_eq!(
            out,
            r#"<a href="https://example.com/a||secret||c"><span data-mx-spoiler>secret</span></a>"#
        );
    }

    #[test]
    fn many_paragraphs_do_not_exhaust_style_stack() {
        let mut html = String::new();
        for _ in 0..150 {
            html.push_str("<p>line</p>");
        }
        html.push_str("<p><span data-mx-spoiler>still masked</span> <b>still bold</b></p>");
        let spans = parse_matrix_html(&html);
        assert!(spans.iter().any(|s| s.kind == SpanKind::Spoiler && s.text == "still masked"));
        assert!(spans.iter().any(|s| s.kind == SpanKind::Bold && s.text == "still bold"));
    }
}
