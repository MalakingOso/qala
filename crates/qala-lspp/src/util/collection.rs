//! `utils/collection.ts`. Key accessors are closures. Results that JS builds
//! as plain objects are `IndexMap<String, _>` reordered like `Object.keys`
//! (integer-like keys first). All sorting goes through `js_sort_by`.

use crate::js::{js_sort_by};

/// Sorted copy. `cmp` is a JS style comparator (negative, zero, positive; NaN counts as zero).
pub fn sort<T: Clone>(arr: &[T], cmp: impl FnMut(&T, &T) -> f64) -> Vec<T> {
    js_sort_by(arr.to_vec(), cmp)
}

pub fn sort_by<T: Clone>(arr: &[T], key: impl Fn(&T) -> f64, is_reverse: bool) -> Vec<T> {
    js_sort_by(arr.to_vec(), |a, b| {
        let (x, y) = (key(a), key(b));
        if is_reverse { y - x } else { x - y }
    })
}

/// Index of the last item matching, or -1.
pub fn find_index_reverse<T>(from: &[T], cb: impl Fn(&T) -> bool) -> i64 {
    from.iter().rposition(cb).map(|i| i as i64).unwrap_or(-1)
}
