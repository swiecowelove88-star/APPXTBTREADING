#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::{
    fs,
    net::{SocketAddr, TcpStream},
    process::{Child, Command},
    sync::Mutex,
    thread,
    time::Duration,
};
use tauri::Manager;
use url::Url;

const SERVER_EXE: &[u8] = include_bytes!("../resources/XTBServer.exe");
const SERVER_URL: &str = "http://127.0.0.1:8787/";

struct LocalServer(Mutex<Option<Child>>);

impl Drop for LocalServer {
    fn drop(&mut self) {
        if let Ok(server) = self.0.get_mut() {
            if let Some(mut child) = server.take() {
                let _ = child.kill();
                let _ = child.wait();
            }
        }
    }
}

fn server_is_ready() -> bool {
    let address = SocketAddr::from(([127, 0, 0, 1], 8787));
    TcpStream::connect_timeout(&address, Duration::from_millis(250)).is_ok()
}

fn start_local_server(app: &tauri::AppHandle) -> Result<Option<Child>, Box<dyn std::error::Error>> {
    if server_is_ready() {
        return Ok(None);
    }

    let app_data = app.path().app_local_data_dir()?;
    fs::create_dir_all(&app_data)?;
    let executable = app_data.join("XTBServer.exe");
    fs::write(&executable, SERVER_EXE)?;

    let mut command = Command::new(executable);
    command.arg("--desktop");
    #[cfg(target_os = "windows")]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x08000000);
    }
    let mut child = command.spawn()?;

    for _ in 0..100 {
        if server_is_ready() {
            return Ok(Some(child));
        }
        if let Some(status) = child.try_wait()? {
            return Err(format!("Lokalny serwer XTB zakończył pracę: {status}").into());
        }
        thread::sleep(Duration::from_millis(100));
    }

    let _ = child.kill();
    let _ = child.wait();
    Err("Lokalny serwer XTB nie odpowiedział na porcie 8787.".into())
}

fn main() {
    tauri::Builder::default()
        .setup(|app| {
            let server = start_local_server(app.handle())?;
            app.manage(LocalServer(Mutex::new(server)));

            if let Some(window) = app.get_webview_window("main") {
                window.navigate(Url::parse(SERVER_URL)?)?;
            }
            Ok(())
        })
        .run(tauri::generate_context!())
        .expect("XTB Analizator PRO nie uruchomił się");
}
