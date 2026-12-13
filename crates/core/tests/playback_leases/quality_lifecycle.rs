use super::work::fixture::Case;
use crate::{
    AudioRequest, OpenedAudio, QualityAudio, QualityRequest, StreamQuality,
    test_support::{hang_guard::hang_guard, media_tool},
};
use std::{
    path::{Path, PathBuf},
    time::Duration,
};

struct ToolGate {
    armed: PathBuf,
    entered: PathBuf,
    gate: PathBuf,
}

impl ToolGate {
    fn install(directory: &Path, tool: &str) -> (Self, PathBuf) {
        let gate = Self {
            armed: directory.join(format!("{tool}-armed")),
            entered: directory.join(format!("{tool}-entered")),
            gate: directory.join(format!("{tool}-gate")),
        };
        for fifo in [&gate.entered, &gate.gate] {
            assert!(
                std::process::Command::new("mkfifo")
                    .arg(fifo)
                    .status()
                    .unwrap()
                    .success()
            );
        }
        let script = media_tool::script(
            directory,
            tool,
            &format!(
                "if [ -e {armed} ]; then rm {armed}; echo $$ > {entered}; read held < {gate}; fi\nexec /usr/bin/{tool} \"$@\"",
                armed = media_tool::quote(&gate.armed),
                entered = media_tool::quote(&gate.entered),
                gate = media_tool::quote(&gate.gate),
            ),
        );
        (gate, script)
    }

    fn arm(&self) {
        std::fs::write(&self.armed, b"").unwrap();
    }

    async fn entered(&self) -> u32 {
        let entered = self.entered.clone();
        tokio::task::spawn_blocking(move || std::fs::read_to_string(entered).unwrap())
            .await
            .unwrap()
            .trim()
            .parse()
            .unwrap()
    }
}

fn alive(pid: u32) -> bool {
    std::process::Command::new("kill")
        .args(["-0", &pid.to_string()])
        .stderr(std::process::Stdio::null())
        .status()
        .unwrap()
        .success()
}

fn end(pid: u32) {
    if alive(pid) {
        let _ = std::process::Command::new("kill")
            .args(["-9", &pid.to_string()])
            .status();
    }
}

fn quality(head: bool) -> QualityRequest {
    QualityRequest {
        quality: StreamQuality::DataSaver,
        start: Duration::ZERO,
        original: AudioRequest { head, range: None },
    }
}

fn counted_probe(directory: &Path, fail_next: Option<&Path>) -> (PathBuf, PathBuf) {
    let calls = directory.join("ffprobe-calls");
    let failure = fail_next.map_or_else(String::new, |path| {
        format!(
            "if [ -e {fail_next} ]; then rm {fail_next}; exit 1; fi\n",
            fail_next = media_tool::quote(path),
        )
    });
    let tool = media_tool::script(
        directory,
        "ffprobe",
        &format!(
            "printf 'probe\\n' >> {calls}\n{failure}exec /usr/bin/ffprobe \"$@\"",
            calls = media_tool::quote(&calls),
        ),
    );
    (tool, calls)
}

async fn counted_case(fail_next: bool) -> (Case, PathBuf, Option<PathBuf>) {
    let mut installed = None;
    let f = Case::configured(|directory, config| {
        let fail = fail_next.then(|| directory.join("ffprobe-fail-next"));
        let (tool, calls) = counted_probe(directory, fail.as_deref());
        config.media_tools.ffprobe = tool;
        installed = Some((calls, fail));
    })
    .await;
    let (calls, fail) = installed.unwrap();
    (f, calls, fail)
}

async fn assert_audio_stream(audio: &mut crate::ConvertedAudio) {
    assert_eq!(audio.content_type, "audio/aac");
    let mut body = audio.body.take().expect("GET conversion body");
    let bytes = body.chunk().await.unwrap().expect("converted audio bytes");
    assert!(bytes.len() >= 2);
    assert_eq!(
        bytes[0], 0xff,
        "AAC ADTS stream must begin with a sync word"
    );
    assert_eq!(bytes[1] & 0xf0, 0xf0);
}

fn probe_count(path: &Path) -> usize {
    std::fs::read_to_string(path)
        .map(|calls| calls.lines().count())
        .unwrap_or_default()
}

async fn gated_case() -> (Case, ToolGate) {
    gated_tool("ffprobe").await
}

async fn gated_tool(tool: &'static str) -> (Case, ToolGate) {
    let mut installed = None;
    let f = Case::configured(|directory, config| {
        let (gate, script) = ToolGate::install(directory, tool);
        if tool == "ffprobe" {
            config.media_tools.ffprobe = script;
        } else {
            config.media_tools.ffmpeg = script;
        }
        installed = Some(gate);
    })
    .await;
    (f, installed.unwrap())
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn releasing_a_lease_joins_its_pending_conversion_probe() {
    let (f, gate) = hang_guard("the gated lease fixture must start", gated_case()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    gate.arm();
    let opening = {
        let playback = f.services.playback.clone();
        let actor = f.actor.clone();
        tokio::spawn(async move {
            playback
                .open_lease_quality_audio(&actor, lease.id, quality(true))
                .await
        })
    };
    let pid = hang_guard("the probe must reach its gate", gate.entered()).await;
    let released = tokio::time::timeout(
        Duration::from_secs(5),
        f.services.playback.release_lease(&f.actor, lease.id),
    )
    .await;
    let probe_alive_after_release = alive(pid);
    end(pid);
    let opened = tokio::time::timeout(Duration::from_secs(5), opening).await;
    f.close().await;
    assert!(matches!(released, Ok(Ok(()))));
    assert!(
        !probe_alive_after_release,
        "release must retire and join the pending probe"
    );
    assert!(matches!(opened, Ok(Ok(Err(_)))));
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn a_converted_chunk_is_withheld_after_the_original_changes_in_place() {
    let f = hang_guard("the lease fixture must start", Case::new()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let opened = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, lease.id, quality(false))
        .await
        .unwrap();
    let QualityAudio::Converted(mut audio) = opened else {
        panic!("a lossless original converts")
    };
    let mut body = audio.body.take().unwrap();
    {
        use std::os::unix::fs::FileExt;
        let file = std::fs::OpenOptions::new()
            .write(true)
            .open(f.path())
            .unwrap();
        file.write_at(&[0x55; 64], 200).unwrap();
    }
    let first = body.chunk().await;
    let reopened = f
        .services
        .playback
        .open_lease_audio(&f.actor, lease.id, AudioRequest::default())
        .await;
    drop(body);
    f.close().await;
    assert!(
        first.is_err(),
        "a changed original must not publish converted bytes"
    );
    assert!(reopened.is_err());
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn an_existing_body_keeps_reading_while_a_second_quality_probe_waits() {
    let (f, gate) = hang_guard("the gated lease fixture must start", gated_case()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let OpenedAudio::Content(mut audio) = f
        .services
        .playback
        .open_lease_audio(&f.actor, lease.id, AudioRequest::default())
        .await
        .unwrap()
    else {
        panic!("original content")
    };
    let mut body = audio.body.take().unwrap();
    gate.arm();
    let probing = {
        let playback = f.services.playback.clone();
        let actor = f.actor.clone();
        tokio::spawn(async move {
            playback
                .open_lease_quality_audio(&actor, lease.id, quality(true))
                .await
        })
    };
    let pid = hang_guard("the second probe must reach its gate", gate.entered()).await;
    let chunk = tokio::time::timeout(Duration::from_secs(3), body.chunk()).await;
    let released = tokio::time::timeout(
        Duration::from_secs(5),
        f.services.playback.release_lease(&f.actor, lease.id),
    )
    .await;
    end(pid);
    let _ = tokio::time::timeout(Duration::from_secs(5), probing).await;
    drop(body);
    f.close().await;
    assert!(
        matches!(chunk, Ok(Ok(Some(_)))),
        "the first body must not wait for a second probe"
    );
    assert!(matches!(released, Ok(Ok(()))));
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn a_quality_head_never_advertises_conversion_after_the_original_changes_during_the_probe() {
    let (f, gate) = hang_guard("the gated lease fixture must start", gated_case()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    gate.arm();
    let probing = {
        let playback = f.services.playback.clone();
        let actor = f.actor.clone();
        tokio::spawn(async move {
            playback
                .open_lease_quality_audio(&actor, lease.id, quality(true))
                .await
        })
    };
    let pid = hang_guard("the probe must reach its gate", gate.entered()).await;
    {
        use std::os::unix::fs::FileExt;
        let file = std::fs::OpenOptions::new()
            .write(true)
            .open(f.path())
            .unwrap();
        file.write_at(&[0x33; 64], 120).unwrap();
    }
    let opened = std::fs::OpenOptions::new().write(true).open(&gate.gate);
    if let Ok(mut writer) = opened {
        use std::io::Write;
        let _ = writer.write_all(b"go\n");
    }
    let probed = tokio::time::timeout(Duration::from_secs(10), probing).await;
    end(pid);
    f.close().await;
    let advertised = matches!(&probed, Ok(Ok(Ok(QualityAudio::Converted(_)))));
    assert!(probed.is_ok(), "the HEAD must finish");
    assert!(
        !advertised,
        "a HEAD must not advertise conversion when the original changed during its probe"
    );
}
#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn releasing_a_lease_retires_an_encoder_that_has_not_produced_output() {
    let (f, gate) = hang_guard("the gated lease fixture must start", gated_tool("ffmpeg")).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    gate.arm();
    let opening = {
        let playback = f.services.playback.clone();
        let actor = f.actor.clone();
        tokio::spawn(async move {
            playback
                .open_lease_quality_audio(&actor, lease.id, quality(false))
                .await
        })
    };
    let pid = hang_guard("the encoder must reach its gate", gate.entered()).await;
    let released = tokio::time::timeout(
        Duration::from_secs(5),
        f.services.playback.release_lease(&f.actor, lease.id),
    )
    .await;
    let encoder_alive_after_release = alive(pid);
    end(pid);
    let opened = tokio::time::timeout(Duration::from_secs(5), opening).await;
    f.close().await;
    assert!(matches!(released, Ok(Ok(()))));
    assert!(
        !encoder_alive_after_release,
        "release must retire and join an encoder still before its first output"
    );
    assert!(matches!(opened, Ok(Ok(Err(_)))));
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn logging_out_stops_a_converted_lease_body() {
    let f = hang_guard("the lease fixture must start", Case::new()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let QualityAudio::Converted(mut audio) = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, lease.id, quality(false))
        .await
        .unwrap()
    else {
        panic!("a lossless original converts")
    };
    let mut body = audio.body.take().unwrap();
    let first = body.chunk().await;
    f.services.identity.logout(&f.token).await.unwrap();
    let after = tokio::time::timeout(Duration::from_secs(5), async {
        loop {
            match body.chunk().await {
                Ok(Some(_)) => continue,
                other => return other,
            }
        }
    })
    .await;
    drop(body);
    f.close().await;
    assert!(matches!(first, Ok(Some(_))));
    assert!(
        matches!(after, Ok(Err(_))),
        "converted bytes must stop once the owning session logs out"
    );
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn a_replaced_original_with_identical_bytes_is_not_converted() {
    let f = hang_guard("the lease fixture must start", Case::new()).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let modified = std::fs::metadata(f.path()).unwrap().modified().unwrap();
    let replacement = f.path().with_extension("replacement");
    std::fs::write(&replacement, std::fs::read(f.path()).unwrap()).unwrap();
    std::fs::File::options()
        .write(true)
        .open(&replacement)
        .unwrap()
        .set_modified(modified)
        .unwrap();
    std::fs::rename(&replacement, f.path()).unwrap();
    let opened = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, lease.id, quality(false))
        .await;
    let reopened = f
        .services
        .playback
        .open_lease_audio(&f.actor, lease.id, AudioRequest::default())
        .await;
    f.close().await;
    assert!(
        !matches!(opened, Ok(QualityAudio::Converted(_))),
        "a different file at the retained path must not be converted"
    );
    assert!(reopened.is_err());
}

#[tokio::test]
async fn a_successful_head_reuses_its_lease_profile_for_get_but_not_another_lease() {
    let (f, calls, _) =
        hang_guard("the counted lease fixture must start", counted_case(false)).await;
    let first = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let baseline = probe_count(&calls);

    let head = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, first.id, quality(true))
        .await
        .unwrap();
    assert!(matches!(head, QualityAudio::Converted(_)));
    assert_eq!(probe_count(&calls) - baseline, 1);

    let QualityAudio::Converted(mut audio) = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, first.id, quality(false))
        .await
        .unwrap()
    else {
        panic!("a lossless original converts")
    };
    assert_audio_stream(&mut audio).await;
    assert_eq!(probe_count(&calls) - baseline, 1);

    let second = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let second_head = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, second.id, quality(true))
        .await
        .unwrap();
    let total_probes = probe_count(&calls) - baseline;
    f.close().await;
    assert!(matches!(second_head, QualityAudio::Converted(_)));
    assert_eq!(total_probes, 2);
}

#[tokio::test]
async fn a_cached_profile_does_not_allow_get_after_its_retained_file_changes() {
    let (f, calls, _) =
        hang_guard("the counted lease fixture must start", counted_case(false)).await;
    let lease = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let baseline = probe_count(&calls);
    let head = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, lease.id, quality(true))
        .await
        .unwrap();
    assert!(matches!(head, QualityAudio::Converted(_)));
    assert_eq!(probe_count(&calls) - baseline, 1);

    {
        use std::os::unix::fs::FileExt;
        let file = std::fs::OpenOptions::new()
            .write(true)
            .open(f.path())
            .unwrap();
        file.write_at(&[0x55; 64], 200).unwrap();
    }
    let get = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, lease.id, quality(false))
        .await;
    let total_probes = probe_count(&calls) - baseline;
    f.close().await;
    assert!(
        get.is_err(),
        "a cached profile must not bypass file validation"
    );
    assert_eq!(total_probes, 1);
}

#[tokio::test]
async fn a_failed_probe_does_not_poison_a_later_request_on_the_same_lease() {
    let (f, calls, fail_next) =
        hang_guard("the failing-probe fixture must start", counted_case(true)).await;
    let first = f
        .services
        .playback
        .begin_lease(&f.actor, f.request())
        .await
        .unwrap();
    let baseline = probe_count(&calls);
    std::fs::write(fail_next.as_ref().unwrap(), b"").unwrap();
    let first_head = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, first.id, quality(true))
        .await
        .unwrap();
    assert!(matches!(first_head, QualityAudio::Original { .. }));
    assert_eq!(probe_count(&calls) - baseline, 1);

    let get = f
        .services
        .playback
        .open_lease_quality_audio(&f.actor, first.id, quality(false))
        .await
        .unwrap();
    let QualityAudio::Converted(mut audio) = get else {
        panic!("a transient probe failure must not be cached")
    };
    assert_audio_stream(&mut audio).await;
    let total_probes = probe_count(&calls) - baseline;
    f.close().await;
    assert_eq!(total_probes, 2);
}
