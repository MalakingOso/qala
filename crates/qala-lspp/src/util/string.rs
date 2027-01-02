//! `utils/string.ts`. Lengths and slices are in UTF-16 code units like JS.

use crate::js::{is_js_whitespace, js_slice, js_trim, js_trim_end};

fn leading_ws_len(line: &str) -> Option<usize> {
    let ws = line.chars().take_while(|c| is_js_whitespace(*c)).count();
    // needs a following non-whitespace char
    if line.chars().nth(ws).is_some() {
        Some(ws)
    } else {
        None
    }
}

pub fn unindent(s: &str) -> String {
    let indent = s.split('\n').filter_map(leading_ws_len).min();
    match indent {
        Some(n) => s
            .split('\n')
            .map(|l| {
                if js_trim(l).is_empty() {
                    String::new()
                } else {
                    js_trim_end(&js_slice(l, n as i64, None)).to_string()
                }
            })
            .collect::<Vec<_>>()
            .join("\n"),
        None => s.to_string(),
    }
}
