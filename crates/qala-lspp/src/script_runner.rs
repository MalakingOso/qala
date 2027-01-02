//! Port of `parser.ts`: `ScriptRunner`, the entry point for running a
//! Liftoscript script.
//!
//! Typical use (what `runFinishDayScript` does):
//!
//! ```ignore
//! let fns = progress::create_script_functions(&settings);
//! let mut ctx = IScriptFnContext { prints: vec![], unit: settings.units, exercise_type: Some(ex) };
//! let mut runner = ScriptRunner::new(
//!     script, &mut state, &mut other_states, &mut bindings, &fns,
//!     settings.units, &mut ctx, IProgramMode::Planner,
//! );
//! runner.execute()?;           // parse + evaluate, mutates state/bindings/ctx
//! let updates = runner.get_updates().to_vec();
//! ```
//!
//! `memoize` from the TS is only a cache and is skipped, as is the alert
//! throttle in `safe`.

#![allow(clippy::result_large_err)]

use indexmap::{IndexMap, IndexSet};

use crate::script_eval::{LiftoscriptEvaluator, SyntaxResult};
use crate::script_fns::{IScriptFunctions};
use crate::script_parse::{self, Node};
use crate::types::{
    ILiftoscriptEvaluatorUpdate, IProgramMode, IProgramState, IScriptBindings,
    IScriptFnContext, IUnit, };

pub struct ScriptRunner<'a> {
    script: &'a str,
    state: &'a mut IProgramState,
    other_states: &'a mut IndexMap<String, IProgramState>,
    bindings: &'a mut IScriptBindings,
    fns: &'a IScriptFunctions<'a>,
    units: IUnit,
    context: &'a mut IScriptFnContext,
    mode: IProgramMode,
    updates: Vec<ILiftoscriptEvaluatorUpdate>,
}

impl<'a> ScriptRunner<'a> {
    #[allow(clippy::too_many_arguments)]
    pub fn new(
        script: &'a str,
        state: &'a mut IProgramState,
        other_states: &'a mut IndexMap<String, IProgramState>,
        bindings: &'a mut IScriptBindings,
        fns: &'a IScriptFunctions<'a>,
        units: IUnit,
        context: &'a mut IScriptFnContext,
        mode: IProgramMode,
    ) -> Self {
        ScriptRunner {
            script,
            state,
            other_states,
            bindings,
            fns,
            units,
            context,
            mode,
            updates: Vec::new(),
        }
    }

    fn evaluator(&mut self) -> LiftoscriptEvaluator<'_> {
        LiftoscriptEvaluator::new(
            self.script,
            &mut *self.state,
            &mut *self.other_states,
            &mut *self.bindings,
            self.fns,
            &mut *self.context,
            self.units,
            self.mode,
        )
    }

    /// `ScriptRunner.parse`: parse the script and run the static checks.
    /// Returns the tree.
    pub fn parse(&mut self) -> SyntaxResult<Node> {
        let tree = script_parse::parse(self.script);
        self.evaluator().parse(&tree)?;
        Ok(tree)
    }

    /// `ScriptRunner.getStateVariableKeys`
    pub fn get_state_variable_keys(&mut self) -> IndexSet<String> {
        let tree = script_parse::parse(self.script);
        self.evaluator().get_state_variable_keys(&tree)
    }

    /// `ScriptRunner.execute`: parse, check and evaluate. Mutates the state,
    /// other states, bindings and function context given to `new`.
    pub fn execute(&mut self) -> SyntaxResult<()> {
        let tree = script_parse::parse(self.script);
        let updates = {
            let mut evaluator = self.evaluator();
            evaluator.parse(&tree)?;
            evaluator.evaluate(&tree)?;
            std::mem::take(&mut evaluator.updates)
        };
        self.updates = updates;
        Ok(())
    }

    /// `ScriptRunner.getUpdates`
    pub fn get_updates(&self) -> &[ILiftoscriptEvaluatorUpdate] {
        &self.updates
    }
}
