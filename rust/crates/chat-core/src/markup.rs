use crate::models::{SpanKind, StyledSpan};

/// Fast, allocation-conscious Matrix HTML (`org.matrix.custom.html`) parser.
///
/// Designed specifically to run off the mobile UI thread:
/// - Handles Matrix spec formatting tags (`<b>`/`<strong>`, `<i>`/`<em>`, `<del>`/`<s>`,
///   `<code>`, `<pre>`, `<blockquote>`, `<a href>`, `<span data-mx-spoiler>`, `<br>`).
/// - Explicitly strips unsafe tags (`<script>`, `<style>`, `<iframe>`) and rejects unsafe URL schemes
///   (`javascript:`, `data:`) so malicious federated messages can never exploit link handlers.
pub fn parse_matrix_html(html: &str) -> Vec<StyledSpan> {
    let mut out: Vec<StyledSpan> = Vec::new();
    let mut style_stack: Vec<(SpanKind, Option<String>)> = Vec::new();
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

                if tag_name == "p" && is_closing {
                    if !current_text.ends_with('\n') && !current_text.is_empty() {
                        current_text.push('\n');
                    }
                    continue;
                }

                if is_closing {
                    flush_span(&mut out, &mut current_text, &style_stack);
                    style_stack.pop();
                } else if !is_self_closing
                    && let Some((kind, href)) = classify_open_tag(&tag_name, tag_body)
                {
                    flush_span(&mut out, &mut current_text, &style_stack);
                    style_stack.push((kind, href));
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
    stack: &[(SpanKind, Option<String>)],
) {
    if current.is_empty() {
        return;
    }
    let (kind, href) = stack
        .last()
        .cloned()
        .unwrap_or((SpanKind::Plain, None));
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
}
