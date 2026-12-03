use super::*;
use crate::planner_parse;

fn settings(id: &str) -> ISettings {
    crate::types::tests::settings_named(id)
}

fn uid(_: usize) -> String {
    "<uid>".to_string()
}

fn eval_err(script: &str, mode: PlannerExerciseEvaluatorMode) -> PlannerSyntaxError {
    let s = settings("lb");
    let tree = planner_parse::parse(script);
    let mut ev = PlannerExerciseEvaluator::new(script, &s, mode, None);
    let mut u = uid;
    match ev.evaluate(&tree, &mut u) {
        IEither::Failure(e) => e,
        IEither::Success(_) => panic!("expected an error for {:?}", script),
    }
}

fn first_exercise(script: &str) -> IPlannerProgramExercise {
    let s = settings("lb");
    let tree = planner_parse::parse(script);
    let mut ev = PlannerExerciseEvaluator::new(script, &s, PlannerExerciseEvaluatorMode::PerDay, None);
    let mut u = uid;
    let IEither::Success(weeks) = ev.evaluate(&tree, &mut u) else {
        panic!("should evaluate {:?}", script)
    };
    weeks[0].days[0].exercises[0].clone()
}

#[test]
fn error_messages_and_ranges() {
    use PlannerExerciseEvaluatorMode::*;
    let e = eval_err("Squat / 3x5 (waytoolong1)", PerDay);
    assert_eq!(e.message, "Label length should be 8 chars max (1:12)");
    assert_eq!((e.line, e.offset, e.from, e.to), (1, 12, 12, 25));
    assert!(matches!(e.details.kind, IErrorKind::LabelTooLong { max: 8 }));

    let cases: &[(&str, PlannerExerciseEvaluatorMode, &str)] = &[
        ("Squat / 3x5\nBench Press / unknownprop: 1", PerDay, "There's no such property exists - 'unknownprop' (2:14)"),
        ("Squat / progress: nope(1)", PerDay, "There's no such progression exists - 'nope'"),
        ("Squat / progress: lp(1lb, 2, 3, 4lb, 5, 6, 7)", PerDay, "Linear Progression 'lp' only has 6 arguments max"),
        ("Squat / progress: lp(5)", PerDay, "1st argument of 'lp' should be weight"),
        ("Squat / progress: custom(a: 1)", PerDay, "'custom' progression requires either"),
        ("Squat / progress: custom(a: 1, 5) {~ weights += 1lb ~}", PerDay, "Invalid argument 5"),
        ("Squat / update: custom(a: 1) {~ state.a = 1 ~}", PerDay, "State variables for the update script are taken from \"progress\" block"),
        ("Squat / update: nope() {~ ~}", PerDay, "There's no such update progression exists - 'nope'"),
        ("Squat / id: nope(1)", PerDay, "There's no such id type - 'nope'"),
        ("Squat / id: tags()", PerDay, "You should provide the list of numbers in \"tags\""),
        ("# Week 1\nSquat / 3x5", PerDay, "You cannot specify weeks in the per-day exercise lists."),
        ("## Day 1\nSquat / 3x5", PerDay, "You cannot specify days in the per-day exercise lists."),
        ("## Day 1\nSquat / 3x5", Full, "You need to specify a week before a day"),
        ("Squat / 3x5", Full, "You should first define a week and a day before listing exercises."),
    ];
    for &(script, mode, prefix) in cases {
        let e = eval_err(script, mode);
        assert!(e.message.starts_with(prefix), "{script:?}: got {:?}", e.message);
    }
    let e = eval_err("Squat / progress: lp(1lb, 2, 3, 4lb, 5, 6, 7)", PerDay);
    assert!(matches!(&e.details.kind, IErrorKind::ProgressionArity { max: 6, .. }));
    let e = eval_err("Squat / progress: custom(a: 1, 5) {~ weights += 1lb ~}", PerDay);
    assert!(matches!(&e.details.kind, IErrorKind::InvalidStateVariable { value } if value == "5"));
}

#[test]
fn line_offsets_odd_input_and_text_eval_edges() {
    use PlannerExerciseEvaluatorMode::*;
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
        for mode in [PerDay, Full, OnSet] {
            let tree = planner_parse::parse(script);
            let mut ev = PlannerExerciseEvaluator::new(script, &s, mode, None);
            let mut u = uid;
            let _ = ev.evaluate(&tree, &mut u);
            let _ = ev.top_line_map(&tree);
            let _ = ev.has_weight_in_unit(&tree, IUnit::Kg);
        }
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

    let p = |args: &[&str]| IPlannerProgramProperty {
        name: "progress".into(), fn_name: "lp".into(), fn_args: args.iter().map(|s| s.to_string()).collect(),
        script: None, body: None, reuse: None, liftoscript_node: None, exercise_type: None,
        exercise_label: None, exercise_key: None, label: None, meta: None,
    };
    assert!(PlannerExerciseEvaluator::is_equal_property(&p(&["a,b"]), &p(&["a", "b"])));
    assert!(!PlannerExerciseEvaluator::is_equal_property(&p(&["a"]), &p(&["b"])));
}

#[test]
fn zero_percent_warmup_quirk() {
    let e = first_exercise("Squat / 3x5 / warmup: 1x5 0%");
    let w = &e.warmup_sets.as_ref().unwrap()[0];
    assert_eq!((w.percentage, w.weight), (None, None));
}
