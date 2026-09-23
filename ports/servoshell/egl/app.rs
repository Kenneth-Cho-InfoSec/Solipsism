/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */
use std::cell::{Cell, RefCell};
use std::rc::Rc;

use dpi::PhysicalSize;
use euclid::{Rect, Scale};
use keyboard_types::{Key, KeyState, NamedKey};
use log::{debug, info, warn};
use raw_window_handle::{DisplayHandle, RawWindowHandle, WindowHandle};
use servo::{
    DeviceIndependentIntRect, DeviceIndependentPixel, DeviceIntSize, DevicePixel, DevicePoint,
    DeviceVector2D, EmbedderControl, EmbedderControlId, EventLoopWaker, ImeEvent, InputEvent,
    KeyboardEvent, LoadStatus, MouseButton, MouseButtonAction, MouseButtonEvent, MouseMoveEvent,
    Opts, Preferences, RefreshDriver, RenderingContext, ScreenGeometry, Scroll, Servo,
    ServoBuilder, SimpleDialog, TouchEvent, TouchEventType, TouchId, TouchPointerType,
    UserContentManager, WebView, WebViewId, WindowRenderingContext, convert_rect_to_css_pixel,
};
use url::Url;

use crate::egl::host_trait::HostTrait;
use crate::prefs::ServoShellPreferences;
use crate::running_app_state::{RunningAppState, UserInterfaceCommand};
use crate::window::{
    PlatformWindow, ServoShellWindow, ServoShellWindowId, TopLevelWebViewCreationRequest,
};

pub(crate) struct EmbeddedPlatformWindow {
    host: Rc<dyn HostTrait>,
    rendering_context: Rc<WindowRenderingContext>,
    /// If the underlying surface was unbound, we can't paint.
    painting_paused: Cell<bool>,
    refresh_driver: Rc<VsyncRefreshDriver>,
    /// Damage waiting for the next Android Choreographer frame. Android must not present
    /// directly from an arbitrary Servo wake-up or input callback.
    pending_repaint: Cell<bool>,
    viewport_rect: RefCell<Rect<i32, DevicePixel>>,
    /// The HiDPI scaling factor to use for the display of [`WebView`]s.
    hidpi_scale_factor: Scale<f32, DeviceIndependentPixel, DevicePixel>,
    /// A list of showing [`InputMethod`] interfaces.
    visible_input_methods: RefCell<Vec<EmbedderControlId>>,
    /// The current title of the active WebView in this window.
    current_title: RefCell<Option<String>>,
    /// The current URL of the active WebView in this window.
    current_url: RefCell<Option<Url>>,
    /// Whether or not the active WebView is currently able to go back.
    current_can_go_back: Cell<bool>,
    /// Whether or not the active WebView is currently able to go forward.
    current_can_go_forward: Cell<bool>,
    /// The current load status of the active WebView.
    current_load_status: Cell<Option<LoadStatus>>,
    /// Preferred colour scheme supplied by the Android browser host.
    theme: Cell<servo::Theme>,

    id: ServoShellWindowId,
}

impl PlatformWindow for EmbeddedPlatformWindow {
    fn as_headed_window(&self) -> Option<&Self> {
        Some(self)
    }

    fn id(&self) -> ServoShellWindowId {
        self.id
    }

    fn theme(&self) -> servo::Theme {
        self.theme.get()
    }

    #[cfg(any(target_os = "android", target_env = "ohos"))]
    fn set_theme(&self, theme: servo::Theme) {
        self.theme.set(theme);
    }

    fn screen_geometry(&self) -> ScreenGeometry {
        let viewport_rect = self.viewport_rect.borrow();
        ScreenGeometry {
            size: viewport_rect.size,
            available_size: viewport_rect.size,
            window_rect: viewport_rect.to_box2d(),
        }
    }

    fn device_hidpi_scale_factor(&self) -> Scale<f32, DeviceIndependentPixel, DevicePixel> {
        self.hidpi_scale_factor
    }

    fn hidpi_scale_factor(&self) -> Scale<f32, DeviceIndependentPixel, DevicePixel> {
        self.hidpi_scale_factor
    }

    fn get_fullscreen(&self) -> bool {
        false
    }

    fn update_user_interface_state(
        &self,
        state: &RunningAppState,
        window: &ServoShellWindow,
    ) -> bool {
        let Some(active_webview) = window.active_webview() else {
            return false;
        };

        let new_title = active_webview.page_title();
        let title_changed = new_title != *self.current_title.borrow();
        if title_changed {
            *self.current_title.borrow_mut() = new_title.clone();
            self.host.on_title_changed(new_title);
        }

        let new_url = active_webview.url();
        let url_changed = new_url != *self.current_url.borrow();
        if url_changed {
            let new_url_string = new_url.as_ref().map(Url::to_string).unwrap_or_default();
            *self.current_url.borrow_mut() = new_url;
            if self.has_platform_focus() {
                self.host.on_url_changed(new_url_string);
            }
        }

        let new_back_forward = (
            active_webview.can_go_back(),
            active_webview.can_go_forward(),
        );
        let old_back_forward = (
            self.current_can_go_back.get(),
            self.current_can_go_forward.get(),
        );
        let back_forward_changed = new_back_forward != old_back_forward;
        if back_forward_changed {
            self.current_can_go_back.set(new_back_forward.0);
            self.current_can_go_forward.set(new_back_forward.1);
            self.host
                .on_history_changed(new_back_forward.0, new_back_forward.1);
        }

        let new_load_status = active_webview.load_status();
        let load_status_changed = Some(new_load_status) != self.current_load_status.get();
        if load_status_changed {
            self.host.notify_load_status_changed(new_load_status);
            if state.servoshell_preferences.memory_output &&
                matches!(new_load_status, LoadStatus::Complete | LoadStatus::Stopped)
            {
                #[cfg(all(feature = "tracing", feature = "tracing-hitrace"))]
                {
                    let (callback, receiver) =
                        servo_base::generic_channel::GenericCallback::new_blocking()
                            .expect("Could not create channel");
                    state.servo().create_memory_report(callback);
                    std::thread::spawn(move || {
                        let result = receiver.recv().expect("Could not get memory report");
                        let reports = result
                            .results
                            .first()
                            .expect("We should have some memory report");
                        let search_string = String::from("resident-according-to-smaps");
                        let sum = reports
                            .reports
                            .iter()
                            .filter(|report| report.path.contains(&search_string))
                            .map(|report| report.size)
                            .sum::<usize>();
                        hitrace::trace_metric_str(
                            "servo_memory_profiling:resident-according-to-smaps/sum",
                            sum as i64,
                        );
                    });
                }
            }
        }

        title_changed || url_changed || back_forward_changed || load_status_changed
    }

    fn request_repaint(&self, window: &ServoShellWindow) {
        if !self.painting_paused.get() {
            window.repaint_webviews();
        }
    }

    fn request_resize(&self, _: &WebView, _: DeviceIntSize) -> Option<DeviceIntSize> {
        None
    }

    fn rendering_context(&self) -> Rc<dyn RenderingContext> {
        self.rendering_context.clone()
    }

    fn window_rect(&self) -> DeviceIndependentIntRect {
        convert_rect_to_css_pixel(
            self.viewport_rect.borrow().to_box2d(),
            self.hidpi_scale_factor(),
        )
    }

    fn show_embedder_control(&self, webview_id: WebViewId, embedder_control: EmbedderControl) {
        let control_id = embedder_control.id();
        match embedder_control {
            EmbedderControl::InputMethod(input_method_control)
                if input_method_control.allow_virtual_keyboard() =>
            {
                self.visible_input_methods.borrow_mut().push(control_id);
                self.host.on_ime_show(input_method_control);
            },
            EmbedderControl::SelectElement(prompt) => {
                self.host.on_show_select_element(webview_id, prompt);
            },
            EmbedderControl::SimpleDialog(SimpleDialog::Alert(alert_dialog)) => {
                self.host.show_alert(alert_dialog.message().into());
                alert_dialog.confirm();
            },
            _ => {}, // The drop implementation will send the default response.
        }
    }

    fn hide_embedder_control(&self, _: WebViewId, control_id: servo::EmbedderControlId) {
        let mut visible_input_methods = self.visible_input_methods.borrow_mut();
        if let Some(index) = visible_input_methods
            .iter()
            .position(|visible_id| *visible_id == control_id)
        {
            visible_input_methods.remove(index);
            self.host.on_ime_hide();
        }
    }

    fn notify_crashed(&self, _webview: WebView, reason: String, backtrace: Option<String>) {
        self.host.on_panic(reason, backtrace);
    }

    fn show_console_message(&self, level: servo::ConsoleLogLevel, message: &str) {
        let level_int = console_log_level_to_int(level.clone());
        log::log!(level.into(), "{message}");
        // Mirror page console output to the Android host (in-app console
        // panel) in addition to logcat. Levels use ConsoleLogLevel order.
        self.host.on_console_message(level_int, message.to_owned());
    }
}

/// Stable integer mapping for `HostTrait::on_console_message`, following
/// `ConsoleLogLevel` declaration order.
fn console_log_level_to_int(level: servo::ConsoleLogLevel) -> i32 {
    match level {
        servo::ConsoleLogLevel::Log => 0,
        servo::ConsoleLogLevel::Debug => 1,
        servo::ConsoleLogLevel::Info => 2,
        servo::ConsoleLogLevel::Warn => 3,
        servo::ConsoleLogLevel::Error => 4,
        servo::ConsoleLogLevel::Trace => 5,
        servo::ConsoleLogLevel::Dir => 6,
    }
}

/// Display string for an evaluated value, mirroring embedder REPL conventions.
fn display_js_value(value: &servo::JSValue) -> String {
    match value {
        servo::JSValue::Undefined => "undefined".to_owned(),
        servo::JSValue::Null => "null".to_owned(),
        servo::JSValue::Boolean(value) => value.to_string(),
        servo::JSValue::Number(value) => {
            if value.is_finite() && value.fract() == 0.0 {
                // `2`, not `2.0`, like consoles print integers.
                format!("{}", *value as i64)
            } else {
                format!("{value}")
            }
        },
        servo::JSValue::String(value) => value.clone(),
        servo::JSValue::Array(_) | servo::JSValue::Object(_) => {
            serde_json::to_string(value).unwrap_or_else(|_| format!("{value:?}"))
        },
        servo::JSValue::Element(description)
        | servo::JSValue::ShadowRoot(description)
        | servo::JSValue::Frame(description)
        | servo::JSValue::Window(description) => description.clone(),
    }
}

/// Display string for an evaluation failure, preferring the script's own
/// message and stack over the internal error shape.
fn display_js_error(error: &servo::JavaScriptEvaluationError) -> String {
    match error {
        servo::JavaScriptEvaluationError::EvaluationFailure(Some(info)) => {
            if let Some(stack) = info.stack.as_ref().filter(|stack| !stack.is_empty()) {
                stack.clone()
            } else if info.message.is_empty() {
                format!("{error:?}")
            } else {
                info.message.clone()
            }
        },
        _ => format!("{error:?}"),
    }
}

pub(crate) struct VsyncRefreshDriver {
    start_frame_callbacks: RefCell<Vec<Box<dyn Fn() + Send>>>,
    /// On OHOS we own the `OH_NativeVSync` handle and request a single callback
    /// only when an observer asks for one.
    #[cfg(target_env = "ohos")]
    native_vsync: ohos_vsync::NativeVsync,
    #[cfg_attr(target_os = "android", expect(dead_code))]
    window_id: ServoShellWindowId,
}

impl VsyncRefreshDriver {
    pub(crate) fn new(window_id: ServoShellWindowId) -> Self {
        Self {
            start_frame_callbacks: Default::default(),
            #[cfg(target_env = "ohos")]
            native_vsync: ohos_vsync::NativeVsync::new("ServoVsync")
                .expect("Failed to create NativeVsync"),
            window_id,
        }
    }

    fn notify_vsync(&self) {
        let start_frame_callbacks: Vec<_> =
            self.start_frame_callbacks.borrow_mut().drain(..).collect();
        for start_frame_callback in start_frame_callbacks {
            start_frame_callback()
        }
    }

    fn has_pending_frame(&self) -> bool {
        !self.start_frame_callbacks.borrow().is_empty()
    }
}

impl RefreshDriver for VsyncRefreshDriver {
    fn observe_next_frame(&self, new_start_frame_callback: Box<dyn Fn() + Send + 'static>) {
        // We only need to request a vsync callback if the queue is empty,
        // otherwise we will already have a pending callback.
        #[cfg_attr(not(target_env = "ohos"), allow(unused_variables))]
        let was_empty = {
            let mut callbacks = self.start_frame_callbacks.borrow_mut();
            let was_empty = callbacks.is_empty();
            callbacks.push(new_start_frame_callback);
            was_empty
        };
        #[cfg(target_env = "ohos")]
        if was_empty {
            super::ohos::request_vsync_callback(&self.native_vsync, self.window_id);
        }
    }
}

pub(crate) struct AppInitOptions {
    pub host: Rc<dyn HostTrait>,
    pub event_loop_waker: Box<dyn EventLoopWaker>,
    pub initial_url: Option<String>,
    pub opts: Opts,
    pub preferences: Preferences,
    pub servoshell_preferences: ServoShellPreferences,
    pub theme: servo::Theme,
    #[cfg(feature = "webxr")]
    pub xr_discovery: Option<servo::webxr::Discovery>,
}

pub struct App {
    pub(crate) state: Rc<RunningAppState>,
    // TODO: multi-window support, like desktop version.
    // This is just an intermediate state, to split refactoring into
    // multiple PRs.
    host: Rc<dyn HostTrait>,
    initial_url: Url,
    initial_theme: servo::Theme,
    default_user_agent: String,
}

#[expect(unused)]
impl App {
    #[servo::servo_tracing::instrument(skip_all, name = "App::new", level = "info")]
    pub(super) fn new(init: AppInitOptions) -> Rc<Self> {
        let mut servo_builder = ServoBuilder::default()
            .opts(init.opts)
            .preferences(init.preferences.clone())
            .protocol_registry(crate::protocols::protocol_registry())
            .event_loop_waker(init.event_loop_waker.clone());
        let servo = servo_builder.build();
        #[cfg(feature = "webxr")]
        servo.register_webxr_registry(Box::new(XrDiscoveryWebXrRegistry::new(init.xr_discovery)));

        let initial_url = init.initial_url.and_then(|string| Url::parse(&string).ok());
        let initial_url = initial_url
            .or_else(|| Url::parse(&init.servoshell_preferences.homepage).ok())
            .or_else(|| Url::parse("about:blank").ok())
            .expect("Failed to parse initial URL");

        let default_user_agent = init.preferences.user_agent.clone();
        let user_content_manager = Rc::new(UserContentManager::new(&servo));
        let state = Rc::new(RunningAppState::new(
            servo,
            init.servoshell_preferences,
            init.event_loop_waker,
            user_content_manager.clone(),
            init.preferences,
        ));

        Rc::new(Self {
            state,
            host: init.host,
            initial_url,
            initial_theme: init.theme,
            default_user_agent,
        })
    }

    /// Add a platform window backing the window `window_id`.
    ///
    /// `window_id` may be an existing window, in which case the platform window will be
    /// re-attached to the existing window and painting resumed.
    pub(crate) fn add_platform_window(
        &self,
        display_handle: DisplayHandle,
        window_handle: WindowHandle,
        viewport_rect: Rect<i32, DevicePixel>,
        hidpi_scale_factor: Scale<f32, DeviceIndependentPixel, DevicePixel>,
        window_id: ServoShellWindowId,
    ) {
        // The surface of an existing window might have been destroyed and created again.
        if let Some(window) = self.state.window(window_id) {
            self.resume_painting_in_window(&window, window_handle, viewport_rect);
            return;
        }
        let viewport_size = viewport_rect.size;
        let refresh_driver = Rc::new(VsyncRefreshDriver::new(window_id));
        let rendering_context = Rc::new(
            WindowRenderingContext::new_with_refresh_driver(
                display_handle,
                window_handle,
                PhysicalSize::new(viewport_size.width as u32, viewport_size.height as u32),
                refresh_driver.clone(),
            )
            .expect("Could not create RenderingContext"),
        );
        let platform_window = Rc::new(EmbeddedPlatformWindow {
            id: window_id,
            host: self.host.clone(),
            rendering_context,
            painting_paused: Cell::new(false),
            refresh_driver,
            pending_repaint: Cell::new(true),
            viewport_rect: RefCell::new(viewport_rect),
            hidpi_scale_factor,
            visible_input_methods: Default::default(),
            current_title: Default::default(),
            current_url: Default::default(),
            current_can_go_back: Default::default(),
            current_can_go_forward: Default::default(),
            current_load_status: Default::default(),
            theme: Cell::new(self.initial_theme),
        });
        self.state.open_window(
            platform_window,
            TopLevelWebViewCreationRequest::WithUrl(self.initial_url.clone()),
        );
    }

    pub(crate) fn servo(&self) -> &Servo {
        &self.state.servo
    }

    pub(crate) fn servoshell_preferences(&self) -> &ServoShellPreferences {
        &self.state.servoshell_preferences
    }

    pub(crate) fn window(&self) -> Rc<ServoShellWindow> {
        self.state
            .focused_window()
            .expect("There is always an active window")
    }

    pub(crate) fn active_or_newest_webview(&self) -> Option<WebView> {
        self.window().active_or_newest_webview()
    }

    pub(crate) fn initial_url(&self) -> Url {
        self.initial_url.clone()
    }

    pub(crate) fn create_and_activate_toplevel_webview(self: &Rc<Self>, url: Url) -> WebView {
        self.window().create_and_activate_toplevel_webview(
            self.state.clone(),
            TopLevelWebViewCreationRequest::WithUrl(url),
        )
    }

    /// The active webview will be immediately valid via `active_or_newest_webview()`
    pub(crate) fn activate_webview(&self, id: WebViewId) {
        let Some(webview) = self.state.webview_by_id(id) else {
            return;
        };
        self.state.window_for_webview(&webview).activate_webview(id);
    }

    /// This is the Servo heartbeat. This needs to be called
    /// everytime wakeup is called or when embedder wants Servo
    /// to act on its pending events.
    pub fn spin_event_loop(&self) {
        if !self
            .state
            .spin_event_loop(None /* create_platform_window */)
        {
            self.host.on_shutdown_complete()
        }
    }

    /// Load an URL.
    pub fn load_uri(&self, location: &str) {
        self.window()
            .queue_user_interface_command(UserInterfaceCommand::Go(location.into()));
        self.spin_event_loop();
    }

    /// Evaluate JavaScript in the active document.
    ///
    /// Android uses this to install small, auditable integration bridges after a page finishes
    /// loading. The bridge is intentionally one-way and does not expose a general Java object to
    /// untrusted page script.
    pub fn evaluate_javascript(&self, script: &str) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.evaluate_javascript(script, |result| {
                if let Err(error) = result {
                    warn!("Android integration script failed: {error:?}");
                }
            });
            self.spin_event_loop();
        }
    }

    /// Evaluate JavaScript and deliver the JSON-encoded result to the host.
    /// The payload is `{"ok":true,"value":"…"}` with a display string, or
    /// `{"ok":false,"error":"…"}`. Display mapping mirrors embedder REPL
    /// conventions (strings raw, `undefined`/`null` named, objects as compact
    /// JSON, DOM nodes as their descriptions).
    pub fn evaluate_javascript_with_callback(&self, script: &str, request_id: i32) {
        let Some(webview) = self.active_or_newest_webview() else {
            self.host.on_javascript_evaluation_complete(
                request_id,
                r#"{"ok":false,"error":"no document"}"#.to_owned(),
            );
            return;
        };
        let host = self.host.clone();
        webview.evaluate_javascript(script, move |result| {
            let payload = match result {
                Ok(value) => serde_json::json!({"ok": true, "value": display_js_value(&value)})
                    .to_string(),
                Err(error) => serde_json::json!({"ok": false, "error": display_js_error(&error)})
                    .to_string(),
            };
            host.on_javascript_evaluation_complete(request_id, payload);
        });
        self.spin_event_loop();
    }

    /// Set the user agent used by DOM APIs and subsequent network requests. An empty override
    /// restores the native Servo Android identity captured when this instance was created.
    pub fn set_user_agent(&self, user_agent: &str) {
        let value = if user_agent.is_empty() {
            self.default_user_agent.clone()
        } else {
            user_agent.to_owned()
        };
        self.servo()
            .set_preference("user_agent", PrefValue::Str(value));
        self.spin_event_loop();
    }

    /// Update the preferred colour scheme for the platform window and all live pages.
    pub fn set_theme(&self, theme: servo::Theme) {
        let window = self.window();
        window.platform_window().set_theme(theme);
        for (_, webview) in window.webviews() {
            webview.notify_theme_change(theme);
        }
        window.set_needs_update();
        window.set_needs_repaint();
        self.spin_event_loop();
    }

    /// Reload the page.
    pub fn reload(&self) {
        self.window()
            .queue_user_interface_command(UserInterfaceCommand::Reload);
        self.spin_event_loop();
    }

    /// Stop loading the page.
    pub fn stop(&self) {
        warn!("TODO can't stop won't stop");
    }

    /// Go back in history.
    pub fn go_back(&self) {
        self.window()
            .queue_user_interface_command(UserInterfaceCommand::Back);
        self.spin_event_loop();
    }

    /// Go forward in history.
    pub fn go_forward(&self) {
        self.window()
            .queue_user_interface_command(UserInterfaceCommand::Forward);
        self.spin_event_loop();
    }

    /// Let Servo know that the platform window has been resized.
    pub fn resize(&self, viewport_rect: Rect<i32, DevicePixel>) {
        self.resize_window(&self.window(), viewport_rect);
    }

    /// Let Servo know that `window` has been resized.
    pub(crate) fn resize_window(
        &self,
        window: &ServoShellWindow,
        viewport_rect: Rect<i32, DevicePixel>,
    ) {
        if let Some(webview) = window.active_or_newest_webview() {
            info!("Setting viewport to {viewport_rect:?}");
            let size = viewport_rect.size;
            webview.resize(PhysicalSize::new(size.width as u32, size.height as u32));
        }
        let platform_window = window.platform_window();
        let embedded_platform_window = platform_window
            .as_headed_window()
            .expect("No headed window");
        *embedded_platform_window.viewport_rect.borrow_mut() = viewport_rect;

        self.spin_event_loop();
    }

    /// Scroll.
    /// x/y are scroll coordinates.
    /// dx/dy are scroll deltas.
    pub fn scroll(&self, dx: f32, dy: f32, x: f32, y: f32) {
        if let Some(webview) = self.active_or_newest_webview() {
            let scroll = Scroll::Delta(DeviceVector2D::new(dx, dy).into());
            let point = DevicePoint::new(x, y).into();
            webview.notify_scroll_event(scroll, point);
            self.spin_event_loop();
        }
    }

    /// Touch event: press down
    pub fn touch_down(&self, x: f32, y: f32, pointer_id: i32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Touch(TouchEvent::new(
                TouchEventType::Down,
                TouchId(pointer_id),
                DevicePoint::new(x, y).into(),
                TouchPointerType::Touch,
            )));
            self.spin_event_loop();
        }
    }

    /// Touch event: move touching finger
    pub fn touch_move(&self, x: f32, y: f32, pointer_id: i32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Touch(TouchEvent::new(
                TouchEventType::Move,
                TouchId(pointer_id),
                DevicePoint::new(x, y).into(),
                TouchPointerType::Touch,
            )));
            self.spin_event_loop();
        }
    }

    /// Touch event: Lift touching finger
    pub fn touch_up(&self, x: f32, y: f32, pointer_id: i32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Touch(TouchEvent::new(
                TouchEventType::Up,
                TouchId(pointer_id),
                DevicePoint::new(x, y).into(),
                TouchPointerType::Touch,
            )));
            self.spin_event_loop();
        }
    }

    /// Cancel touch event
    pub fn touch_cancel(&self, x: f32, y: f32, pointer_id: i32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Touch(TouchEvent::new(
                TouchEventType::Cancel,
                TouchId(pointer_id),
                DevicePoint::new(x, y).into(),
                TouchPointerType::Touch,
            )));
            self.spin_event_loop();
        }
    }

    /// Register a mouse movement.
    pub fn mouse_move(&self, x: f32, y: f32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::MouseMove(MouseMoveEvent::new(
                DevicePoint::new(x, y).into(),
            )));
            self.spin_event_loop();
        }
    }

    /// Register a mouse button press.
    pub fn mouse_down(&self, x: f32, y: f32, button: MouseButton) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::MouseButton(MouseButtonEvent::new(
                MouseButtonAction::Down,
                button,
                DevicePoint::new(x, y).into(),
            )));
            self.spin_event_loop();
        }
    }

    /// Register a mouse button release.
    pub fn mouse_up(&self, x: f32, y: f32, button: MouseButton) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::MouseButton(MouseButtonEvent::new(
                MouseButtonAction::Up,
                button,
                DevicePoint::new(x, y).into(),
            )));
            self.spin_event_loop();
        }
    }

    /// Start pinchzoom.
    /// x/y are pinch origin coordinates.
    pub fn pinchzoom_start(&self, factor: f32, x: f32, y: f32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.adjust_pinch_zoom(factor, DevicePoint::new(x, y));
            self.spin_event_loop();
        }
    }

    /// Pinchzoom.
    /// x/y are pinch origin coordinates.
    pub fn pinchzoom(&self, factor: f32, x: f32, y: f32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.adjust_pinch_zoom(factor, DevicePoint::new(x, y));
            self.spin_event_loop();
        }
    }

    /// End pinchzoom.
    /// x/y are pinch origin coordinates.
    pub fn pinchzoom_end(&self, factor: f32, x: f32, y: f32) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.adjust_pinch_zoom(factor, DevicePoint::new(x, y));
            self.spin_event_loop();
        }
    }

    pub fn key_down(&self, key: Key) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Keyboard(KeyboardEvent::from_state_and_key(
                KeyState::Down,
                key,
            )));
            self.spin_event_loop();
        }
    }

    pub fn key_up(&self, key: Key) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Keyboard(KeyboardEvent::from_state_and_key(
                KeyState::Up,
                key,
            )));
            self.spin_event_loop();
        }
    }

    pub fn key_event(&self, event: keyboard_types::KeyboardEvent) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Keyboard(KeyboardEvent::new(event)));
            self.spin_event_loop();
        }
    }

    pub fn ime_insert_text(&self, text: String) {
        // In OHOS, we get empty text after the intended text.
        if text.is_empty() {
            return;
        }

        let Some(webview) = self.active_or_newest_webview() else {
            return;
        };

        webview.notify_input_event(InputEvent::Keyboard(KeyboardEvent::from_state_and_key(
            KeyState::Down,
            Key::Named(NamedKey::Process),
        )));
        webview.notify_input_event(InputEvent::Ime(ImeEvent::Commit(text)));
        webview.notify_input_event(InputEvent::Keyboard(KeyboardEvent::from_state_and_key(
            KeyState::Up,
            Key::Named(NamedKey::Process),
        )));
        self.spin_event_loop();
    }

    pub fn ime_dismissed(&self) {
        if let Some(webview) = self.active_or_newest_webview() {
            webview.notify_input_event(InputEvent::Ime(ImeEvent::Dismissed));
        }
        self.host.on_ime_hide();
        self.spin_event_loop();
    }

    // This function is deprecated and should be removed once android supports multi-window.
    pub fn notify_vsync_legacy(&self) {
        let platform_window = self.window().platform_window();
        let embedded_platform_window = platform_window
            .as_headed_window()
            .expect("No headed window");
        embedded_platform_window.refresh_driver.notify_vsync();
        self.spin_event_loop();
        if embedded_platform_window.pending_repaint.replace(false) {
            self.window().repaint_webviews();
        }
    }

    /// True when Android should request one Choreographer callback. This mirrors Chromium
    /// WebView's demand-driven BeginFrame source and provides back-pressure to the embedder.
    pub fn needs_vsync(&self) -> bool {
        let platform_window = self.window().platform_window();
        let Some(embedded_platform_window) = platform_window.as_headed_window() else {
            // Surface teardown can interleave with frame callbacks. Missing the
            // window here must not panic: unwinding across JNI wedges the
            // embedder blank with painting half-torn-down.
            return false;
        };
        embedded_platform_window.pending_repaint.get() ||
            embedded_platform_window.refresh_driver.has_pending_frame()
    }

    pub fn notify_vsync(&self, window_id: ServoShellWindowId) {
        if let Some(window) = self.state.window(window_id) {
            let platform_window = window.platform_window();
            let embedded_platform_window = platform_window
                .as_headed_window()
                .expect("No headed window");
            embedded_platform_window.refresh_driver.notify_vsync();
        } else {
            debug!("Window {window_id:?} not found - dropping vsync notification");
        }
        self.spin_event_loop();
    }

    pub fn pause_painting(&self) {
        let window = self.window();
        self.pause_painting_in_window(&window);
        self.spin_event_loop();
    }

    pub fn pause_painting_in_window(&self, window: &ServoShellWindow) {
        let platform_window = window.platform_window();
        let embedded_platform_window = platform_window
            .as_headed_window()
            .expect("No headed window");
        if embedded_platform_window.painting_paused.replace(true) {
            return;
        }
        if let Err(error) = embedded_platform_window.rendering_context.take_window() {
            warn!("Unbinding native surface from context failed ({error:?})");
        }
        // We need to explicitly make the context current again, to avoid the old surface still being current.
        if let Err(error) = embedded_platform_window.rendering_context.make_current() {
            warn!("Making the context current without a surface failed ({error:?})");
        }
    }

    pub fn resume_painting(
        &self,
        window_handle: RawWindowHandle,
        viewport_rect: Rect<i32, DevicePixel>,
    ) {
        let window_handle = unsafe { WindowHandle::borrow_raw(window_handle) };
        let platform_window = self.window();
        self.resume_painting_in_window(&platform_window, window_handle, viewport_rect);
    }

    pub fn resume_painting_in_window(
        &self,
        window: &ServoShellWindow,
        window_handle: WindowHandle,
        viewport_rect: Rect<i32, DevicePixel>,
    ) {
        let size = viewport_rect.size.to_u32();
        let platform_window = window.platform_window();
        let embedded_platform_window = platform_window
            .as_headed_window()
            .expect("No headed window");
        match embedded_platform_window
            .rendering_context
            .set_window(window_handle, PhysicalSize::new(size.width, size.height))
        {
            Ok(()) => embedded_platform_window.painting_paused.set(false),
            Err(error) => warn!("Binding native surface to context failed ({error:?})"),
        }
        self.resize_window(window, viewport_rect);
        embedded_platform_window.request_repaint(window);
    }
}

#[cfg(feature = "webxr")]
pub(crate) struct XrDiscoveryWebXrRegistry {
    xr_discovery: RefCell<Option<servo::webxr::Discovery>>,
}

#[cfg(feature = "webxr")]
impl XrDiscoveryWebXrRegistry {
    pub(crate) fn new(xr_discovery: Option<servo::webxr::Discovery>) -> Self {
        Self {
            xr_discovery: RefCell::new(xr_discovery),
        }
    }
}

#[cfg(feature = "webxr")]
impl servo::webxr::WebXrRegistry for XrDiscoveryWebXrRegistry {
    fn register(&self, registry: &mut servo::webxr::MainThreadRegistry) {
        log::debug!("XrDiscoveryWebXrRegistry::register");
        if let Some(discovery) = self.xr_discovery.take() {
            registry.register(discovery);
        }
    }
}
