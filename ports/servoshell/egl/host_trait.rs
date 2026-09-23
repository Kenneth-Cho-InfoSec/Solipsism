/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

use servo::{InputMethodControl, LoadStatus, SelectElement, WebViewId};

/// Callbacks implemented by embedder. Called by our RunningAppState, generally on behalf of Servo.
pub trait HostTrait {
    fn show_alert(&self, message: String);
    /// Notify that the load status of the page has changed.
    ///
    /// Started:
    ///  - "Reload button" should be disabled.
    ///  - "Stop button" should be enabled.
    ///  - Throbber starts spinning.
    ///
    /// Complete:
    ///  - "Reload button" should be enabled.
    ///  - "Stop button" should be disabled.
    ///  - Throbber stops spinning.
    fn notify_load_status_changed(&self, load_status: LoadStatus);
    /// Page title has changed.
    fn on_title_changed(&self, title: Option<String>);
    /// Page URL has changed.
    fn on_url_changed(&self, url: String);
    /// Back/forward state has changed.
    /// Back/forward buttons need to be disabled/enabled.
    fn on_history_changed(&self, can_go_back: bool, can_go_forward: bool);
    /// Servo finished shutting down.
    fn on_shutdown_complete(&self);
    /// A text input is focused.
    fn on_ime_show(&self, input_method_control: InputMethodControl);
    /// Input lost focus
    fn on_ime_hide(&self);
    /// Called when a `<select>` element is clicked.
    fn on_show_select_element(&self, webview_id: WebViewId, prompt: SelectElement);
    /// Called when we get a panic message from constellation
    fn on_panic(&self, reason: String, backtrace: Option<String>);
    /// Page script called a `console.*` API. Levels are `ConsoleLogLevel`
    /// discriminants (Log=0, Debug=1, Info=2, Warn=3, Error=4, Trace=5, Dir=6).
    /// Embedders without a console UI keep the default no-op.
    fn on_console_message(&self, _level: i32, _message: String) {}
    /// An `evaluateJavascriptWithCallback` request completed. `result_json`
    /// is `{"ok":true,"value":<JSON>}` or `{"ok":false,"error":"…"}`.
    /// Embedders without eval support keep the default no-op.
    fn on_javascript_evaluation_complete(&self, _request_id: i32, _result_json: String) {}
}
