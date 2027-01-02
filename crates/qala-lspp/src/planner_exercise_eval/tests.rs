use super::*;
use crate::planner_parse;

fn settings(id: &str) -> ISettings {
    crate::types::tests::settings_named(id)
}

fn uid(_: usize) -> String {
    "<uid>".to_string()
}

fn eval_err(script: &str) -> PlannerSyntaxError {
    let s = settings("lb");
    let tree = planner_parse::parse(script);
    let mut ev = PlannerExerciseEvaluator::new(script, &s, None);
    let mut u = uid;
    match ev.evaluate(&tree, &mut u) {
        IEither::Failure(e) => e,
        IEither::Success(_) => panic!("expected an error for {:?}", script),
    }
}

fn first_exercise(script: &str) -> IPlannerProgramExercise {
    let s = settings("lb");
    let tree = planner_parse::parse(script);
    let mut ev = PlannerExerciseEvaluator::new(script, &s, None);
    let mut u = uid;
    let IEither::Success(weeks) = ev.evaluate(&tree, &mut u) else {
        panic!("should evaluate {:?}", script)
    };
    weeks[0].days[0].exercises[0].clone()
}

#[test]
fn error_messages_and_ranges() {
    let e = eval_err("Squat / 3x5 (waytoolong1)");
    assert_eq!(e.message, "Label length should be 8 chars max (1:12)");
    assert_eq!((e.line, e.offset, e.from, e.to), (1, 12, 12, 25));
    assert!(matches!(e.details.kind, IErrorKind::LabelTooLong { max: 8 }));

    let cases: &[(&str, &str)] = &[
        ("Squat / 3x5\nBench Press / unknownprop: 1", "There's no such property exists - 'unknownprop' (2:14)"),
        ("Squat / progress: nope(1)", "There's no such progression exists - 'nope'"),
        ("Squat / progress: lp(1lb, 2, 3, 4lb, 5, 6, 7)", "Linear Progression 'lp' only has 6 arguments max"),
        ("Squat / progress: lp(5)", "1st argument of 'lp' should be weight"),
        ("Squat / progress: custom(a: 1)", "'custom' progression requires either"),
        ("Squat / progress: custom(a: 1, 5) {~ weights += 1lb ~}", "Invalid argument 5"),
        ("Squat / update: custom(a: 1) {~ state.a = 1 ~}", "State variables for the update script are taken from \"progress\" block"),
        ("Squat / update: nope() {~ ~}", "There's no such update progression exists - 'nope'"),
        ("Squat / id: nope(1)", "There's no such id type - 'nope'"),
        ("Squat / id: tags()", "You should provide the list of numbers in \"tags\""),
        ("# Week 1\nSquat / 3x5", "You cannot specify weeks in the per-day exercise lists."),
        ("## Day 1\nSquat / 3x5", "You cannot specify days in the per-day exercise lists."),
    ];
    for &(script, prefix) in cases {
        let e = eval_err(script);
        assert!(e.message.starts_with(prefix), "{script:?}: got {:?}", e.message);
    }
    let e = eval_err("Squat / progress: lp(1lb, 2, 3, 4lb, 5, 6, 7)");
    assert!(matches!(&e.details.kind, IErrorKind::ProgressionArity { max: 6, .. }));
    let e = eval_err("Squat / progress: custom(a: 1, 5) {~ weights += 1lb ~}");
    assert!(matches!(&e.details.kind, IErrorKind::InvalidStateVariable { value } if value == "5"));
}

#[test]
fn line_offsets_odd_input_and_text_eval_edges() {
    for &(s, off, want) in &[
        ("ab\ncd", 0, (1, 0)),
        ("ab\ncd", 2, (1, 2)),
        ("ab\ncd", 3, (2, 0)),
        ("ab\ncd", 9, (2, 3)),
        ("", 0, (1, 0)),
        ("a\n", 2, (2, 0)),
        ("\u{1F642}x\ny", 3, (1, 3)),
        ("\u{1F642}x\ny", 4, (2, 0)),
    ] {
        assert_eq!(get_line_and_offset_at(s, off), want);
    }

    let s = settings("lb");
    for script in ["", "{", "/", "///", "[", "Squat[", "Squat / (", "# \n## \n", "\u{1F642}", "Squat / 3x5 @", "Squat / ...", "Squat / warmup:"] {
        let tree = planner_parse::parse(script);
        let mut ev = PlannerExerciseEvaluator::new(script, &s, None);
        let mut u = uid;
        let _ = ev.evaluate(&tree, &mut u);
        let _ = ev.top_line_map(&tree);
    }

    let w = planner_program_evaluate_text("");
    assert_eq!((w.len(), w[0].days[0].name.as_str()), (1, "Day 1"));
    let _ = planner_program_evaluate_text("## Day\nSquat / 3x5\n# Week\n");
    let w = planner_program_evaluate_text("// week note\n# W1\n// day note\n## D1\nSquat / 3x5\n/// triple\n\n## D2\nBench / 3x5");
    assert_eq!((w[0].description.as_deref(), w[0].days[0].description.as_deref()), (Some("week note"), Some("day note")));
}

#[test]
fn equality_helpers_and_meta_state_keys() {
    let a = first_exercise("Squat / 3x5 / progress: custom(inc: 5lb) {~ weights += state.inc ~}");
    let b = first_exercise("Bench Press / 3x5 / progress: custom(inc: 5lb) {~ weights += state.inc ~}");
    let c = first_exercise("Squat / 3x5 / progress: custom(inc: 10lb) {~ weights += state.inc ~}");
    assert!(PlannerExerciseEvaluator::is_equal_progress(a.progress.as_ref().unwrap(), b.progress.as_ref().unwrap()));
    assert!(!PlannerExerciseEvaluator::is_equal_progress(a.progress.as_ref().unwrap(), c.progress.as_ref().unwrap()));

    let u1 = first_exercise("Squat / 3x5 / update: custom() {~ state.n = 1 ~}");
    let u2 = first_exercise("Squat / 3x5 / update: custom() {~ state.n = 2 ~}");
    let (x, y) = (u1.update.as_ref().unwrap(), u2.update.as_ref().unwrap());
    assert!(PlannerExerciseEvaluator::is_equal_update(x, x));
    assert!(!PlannerExerciseEvaluator::is_equal_update(x, y));
    let keys: Vec<&String> = x.meta.as_ref().and_then(|m| m.state_keys.as_ref()).unwrap().iter().collect();
    assert_eq!(keys, vec!["n"]);
}

#[test]
fn zero_percent_warmup_quirk() {
    let e = first_exercise("Squat / 3x5 / warmup: 1x5 0%");
    let w = &e.warmup_sets.as_ref().unwrap()[0];
    assert_eq!((w.percentage, w.weight), (None, None));
}
