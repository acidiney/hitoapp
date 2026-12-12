use crate::{
    Config,
    api::{
        self, avatar, browsing, catalog, collection, downloads, identity, jobs, player,
        playlist_follow, plugin_authorization, plugins, podcasts, progress, providers,
        source_bindings, source_choice, source_preference, source_preparation, source_refresh,
        source_resolution, storage,
    },
    inertia::{self, props::*},
    security, telemetry,
};
use api::host_browser::{HostBrowser, HostBrowserAccess};
use api::host_folders::{HostFolderAccess, HostFolders};
use api::host_place::{HostPlace, HostPlaceAccess};
use axum::{Extension, Router, middleware, routing::get};
use hito_core::Services;
use std::sync::Arc;
use utoipa::{
    OpenApi,
    openapi::{
        self,
        security::{ApiKey, ApiKeyValue, Http, HttpAuthScheme, SecurityScheme},
    },
};
use utoipa_axum::{router::OpenApiRouter, routes};

#[derive(OpenApi)]
#[openapi(
    info(title = "Hito API", version = "1.0.0"),
    components(schemas(
        PageComponent,
        hito_core::CatalogSort,
        hito_core::RecordingAvailability,
        hito_core::StreamQuality,
        SharedPageProps,
        LoginPageProps,
        LockPageProps,
        HomePageProps,
        SearchPageProps,
        CatalogPageProps,
        AlbumIndexPageProps,
        AlbumPageProps,
        AlbumDetailsPageProps,
        ArtistIndexPageProps,
        ArtistIdentityGroupPageProps,
        CatalogAlbumPageProps,
        ArtistPageProps,
        RecordingDetailsPageProps,
        PlaylistIndexPageProps,
        PlaylistPageProps,
        AudiobookIndexPageProps,
        AudiobookPageProps,
        HistoryPageProps,
        SettingsPageProps,
        QueuePageProps,
        DiscoverPageProps,
        GenrePageProps,
        PodcastIndexPageProps,
        PodcastPageProps,
    ))
)]
struct Contract;

fn api_routes() -> OpenApiRouter<Services> {
    let mut router = OpenApiRouter::with_openapi(Contract::openapi());
    router = plugin_routes(router);
    router = account_routes(router);
    router = library_routes(router);
    router = metadata_routes(router);
    router = collection_routes(router);
    router = player_routes(router);
    if let Some(components) = router.get_openapi_mut().components.as_mut() {
        components.add_security_scheme(
            "session",
            SecurityScheme::ApiKey(ApiKey::Cookie(ApiKeyValue::new("hito_session"))),
        );
        components.add_security_scheme(
            "bearer",
            SecurityScheme::Http(Http::new(HttpAuthScheme::Bearer)),
        );
    }
    router
}

fn plugin_routes(router: OpenApiRouter<Services>) -> OpenApiRouter<Services> {
    router
        .routes(routes!(plugins::settings, plugins::install))
        .routes(routes!(plugins::preview))
        .routes(routes!(plugins::offer))
        .routes(routes!(plugins::withdraw))
        .routes(routes!(plugins::refresh))
        .routes(routes!(plugins::check_declaration))
        .routes(routes!(plugins::remove))
        .routes(routes!(plugins::clear_credential))
        .routes(routes!(plugin_authorization::begin))
        .routes(routes!(plugin_authorization::status))
        .routes(routes!(plugin_authorization::complete))
        .routes(routes!(api::host_browser::launch))
        .routes(routes!(
            plugin_authorization::connection,
            plugin_authorization::disconnect
        ))
        .routes(routes!(plugin_authorization::callback))
        .routes(routes!(providers::search))
        .routes(routes!(providers::adopt))
}

fn account_routes(router: OpenApiRouter<Services>) -> OpenApiRouter<Services> {
    router
        .routes(routes!(api::health))
        .routes(routes!(api::contract))
        .routes(routes!(identity::setup_status, identity::setup))
        .routes(routes!(identity::login))
        .routes(routes!(identity::logout))
        .routes(routes!(identity::me))
        .routes(routes!(identity::lock_status))
        .routes(routes!(identity::lock))
        .routes(routes!(identity::unlock))
        .routes(routes!(identity::record_activity))
        .routes(routes!(identity::update_display_name))
        .routes(routes!(avatar::update_avatar, avatar::remove_avatar))
        .routes(routes!(avatar::account_avatar))
        .routes(routes!(identity::change_password))
        .routes(routes!(identity::delete_own_account))
        .routes(routes!(identity::sessions, identity::revoke_other_sessions))
        .routes(routes!(identity::revoke_session))
        .routes(routes!(identity::set_pin))
        .routes(routes!(identity::remove_pin))
        .routes(routes!(identity::users, identity::create_user))
        .routes(routes!(identity::delete_user))
        .routes(routes!(identity::grant_access, identity::revoke_access))
        .routes(routes!(
            api::automatic_copies::budget,
            api::automatic_copies::update_budget
        ))
        .routes(routes!(
            api::automatic_copies::status,
            api::automatic_copies::update
        ))
        .routes(routes!(
            api::community::preferences,
            api::community::update_preferences
        ))
        .routes(routes!(
            api::community::ranking_preferences,
            api::community::update_ranking_preferences
        ))
        .routes(routes!(api::community::reset_credentials))
        .routes(routes!(api::community::successful_playback))
        .routes(routes!(api::community::suggest_same_recording))
}

fn library_routes(router: OpenApiRouter<Services>) -> OpenApiRouter<Services> {
    router
        .routes(routes!(podcasts::subscriptions, podcasts::subscribe))
        .routes(routes!(podcasts::episodes))
        .routes(routes!(podcasts::refresh))
        .routes(routes!(podcasts::unsubscribe))
        .routes(routes!(catalog::libraries))
        .routes(routes!(api::home::home))
        .routes(routes!(api::catalog_snapshots::begin))
        .routes(routes!(api::catalog_snapshots::page))
        .routes(routes!(api::catalog_snapshots::release))
        .routes(routes!(
            api::playback_leases::begin,
            api::playback_leases::release_client
        ))
        .routes(routes!(api::automatic_copies::announce))
        .routes(routes!(
            api::playback_leases::status,
            api::playback_leases::release
        ))
        .routes(routes!(api::playback_leases::audio))
        .routes(routes!(api::playback_leases::audio_head))
        .routes(routes!(catalog::recordings))
        .routes(routes!(catalog::recordings_lookup))
        .routes(routes!(progress::saved_playback))
        .routes(routes!(browsing::releases))
        .routes(routes!(browsing::release))
        .routes(routes!(browsing::artists))
        .routes(routes!(browsing::artist))
        .routes(routes!(api::genres::list))
        .routes(routes!(api::genres::detail))
        .routes(routes!(api::genres::tracks))
        .routes(routes!(catalog::sources))
        .routes(routes!(api::recording_groups::copies))
        .routes(routes!(api::recording_groups::split))
        .routes(routes!(catalog::playback_sources))
        .routes(routes!(downloads::create, downloads::status))
        .routes(routes!(
            downloads::create_playlist,
            downloads::playlist_status
        ))
        .routes(routes!(downloads::remove))
        .routes(routes!(source_bindings::review))
        .routes(routes!(source_bindings::attach))
        .routes(routes!(source_bindings::lookup))
        .routes(routes!(
            source_choice::source_choice,
            source_choice::choose_source
        ))
        .routes(routes!(source_choice::reset_source_choice))
        .routes(routes!(
            source_preference::source_preferences,
            source_preference::update_source_preferences
        ))
        .routes(routes!(
            source_preference::source_readiness_preference,
            source_preference::update_source_readiness_preference
        ))
        .routes(routes!(
            source_preparation::create,
            source_preparation::status
        ))
        .routes(routes!(source_refresh::refresh_sources))
        .routes(routes!(source_resolution::resolve_source))
}

fn metadata_routes(router: OpenApiRouter<Services>) -> OpenApiRouter<Services> {
    router
        .routes(routes!(
            api::artist_catalog::settings,
            api::artist_catalog::update_settings
        ))
        .routes(routes!(api::artist_catalog::update_automation))
        .routes(routes!(api::artist_review::context))
        .routes(routes!(api::artist_review::member_context))
        .routes(routes!(api::artist_review::search))
        .routes(routes!(api::artist_review::member_search))
        .routes(routes!(api::artist_review::preview))
        .routes(routes!(api::artist_review::member_preview))
        .routes(routes!(api::artist_review::releases))
        .routes(routes!(api::artist_review::confirm))
        .routes(routes!(api::artist_review::member_confirm))
        .routes(routes!(
            api::artist_identity::read,
            api::artist_identity::choose
        ))
        .routes(routes!(
            api::artist_identity::member_read,
            api::artist_identity::member_choose
        ))
        .routes(routes!(api::artist_identity::reset))
        .routes(routes!(api::artist_identity::member_reset))
        .routes(routes!(api::artist_identity::apply_to_credit))
        .routes(routes!(
            api::artist_identity::member_identity,
            api::artist_identity::apply_to_member_credits
        ))
        .routes(routes!(api::artist_matching::run))
        .routes(routes!(api::artist_matching::run_provider_evidence))
        .routes(routes!(api::artist_matching::status))
        .routes(routes!(api::artist_matching::suggestions))
        .routes(routes!(api::artist_matching::dismiss))
        .routes(routes!(api::artist_matching::restore))
        .routes(routes!(api::artist_review_queue::queue))
        .routes(routes!(api::artist_review_queue::confirm))
        .routes(routes!(api::artist_review_queue::dismiss))
        .routes(routes!(api::artist_review_queue::dismissed))
        .routes(routes!(api::artist_review_queue::restore))
        .routes(routes!(api::artist_identity_groups::list))
        .routes(routes!(api::artist_identity_groups::radio))
        .routes(routes!(api::artist_identity_groups::read))
        .routes(routes!(api::artist_identity_groups::changes))
        .routes(routes!(api::artist_identity_groups::split))
        .routes(routes!(api::artist_identity_groups::undo))
        .routes(routes!(api::artist_corrections::list))
        .routes(routes!(api::artist_corrections::promote))
        .routes(routes!(api::artist_corrections::undo))
        .routes(routes!(api::artist_profiles::associations))
        .routes(routes!(api::artist_profiles::profile))
        .routes(routes!(api::artist_profiles::changes))
        .routes(routes!(api::artist_profiles::unlink))
        .routes(routes!(api::artist_profiles::undo))
        .routes(routes!(api::artist_discography::read))
        .routes(routes!(api::artist_discography::library))
        .routes(routes!(api::artist_similarity::read))
        .routes(routes!(api::album_editions::track_list))
        .routes(routes!(api::album_editions::tagged_edition))
        .routes(routes!(api::album_editions::track_audio))
        .routes(routes!(api::album_editions::add))
        .routes(routes!(api::album_editions::undo))
        .routes(routes!(api::album_editions::saved_track_list))
        .routes(routes!(api::album_editions::library_level))
        .routes(routes!(api::album_editions::choose))
        .routes(routes!(api::album_editions::clear))
        .routes(routes!(api::artist_editions::list))
        .routes(routes!(api::artist_release_group::read))
        .routes(routes!(api::artist_editions::track_list))
        .routes(routes!(api::artist_editions::add))
        .routes(routes!(api::artist_editions::track_audio))
        .routes(routes!(api::featured::shelf))
        .routes(routes!(api::featured::artwork))
        .routes(routes!(api::featured::open_playlist))
        .routes(routes!(api::lyrics::read))
        .routes(routes!(api::lyrics::providers))
        .routes(routes!(api::automatic_lyrics::read))
        .routes(routes!(api::lyric_identities::services))
        .routes(routes!(api::lyric_identities::candidates))
        .routes(routes!(api::lyric_identities::review))
        .routes(routes!(api::lyric_identities::retain))
        .routes(routes!(api::lyric_identities::identities))
        .routes(routes!(api::lyric_identities::remove))
        .routes(routes!(api::lyric_identities::read))
        .routes(routes!(api::metadata::recording_metadata))
        .routes(routes!(api::metadata::release_metadata))
        .routes(routes!(api::artwork::artwork))
        .routes(routes!(api::artwork::artwork_availability))
        .routes(routes!(api::artwork::fetch_recording_artwork))
        .routes(routes!(api::artwork::artwork_fetch))
        .routes(routes!(api::artwork::release_artwork))
        .routes(routes!(api::artwork::cover_art))
        .routes(routes!(api::collection_artwork::release_availability))
        .routes(routes!(api::collection_artwork::fetch_release))
        .routes(routes!(api::collection_artwork::release_fetch))
        .routes(routes!(api::playlist_artwork::availability))
        .routes(routes!(api::playlist_artwork::enqueue))
        .routes(routes!(api::playlist_artwork::receipt))
        .routes(routes!(api::playlist_artwork::image))
}

fn collection_routes(router: OpenApiRouter<Services>) -> OpenApiRouter<Services> {
    router
        .routes(routes!(catalog::audio, catalog::audio_head))
        .routes(routes!(jobs::scan))
        .routes(routes!(jobs::job))
        .routes(routes!(storage::directories))
        .routes(routes!(storage::browse))
        .routes(routes!(storage::folders, storage::connect))
        .routes(routes!(api::host_folders::offer))
        .routes(routes!(api::host_folders::choose))
        .routes(routes!(api::host_place::offer))
        .routes(routes!(api::host_place::change))
        .routes(routes!(api::host_place::forget_me))
        .routes(routes!(storage::remove))
        .routes(routes!(storage::scan))
        .routes(routes!(storage::remove_missing_recordings))
        .routes(routes!(collection::playlists))
        .routes(routes!(collection::playlist))
        .routes(routes!(api::audiobooks::list))
        .routes(routes!(api::audiobooks::page))
        .routes(routes!(api::audiobooks::detail))
        .routes(routes!(api::audiobooks::playback))
        .routes(routes!(api::audiobooks::check_chapters))
        .routes(routes!(api::audiobooks::admission))
        .routes(routes!(collection::import_provider_playlist))
        .routes(routes!(collection::refresh_imported_playlist_metadata))
        .routes(routes!(playlist_follow::follow_provider_playlist))
        .routes(routes!(playlist_follow::playlist_follow))
        .routes(routes!(playlist_follow::refresh_followed_playlist))
        .routes(routes!(collection::sync, collection::sync_events))
        .routes(routes!(api::changes::events))
        .routes(routes!(collection::activity))
        .routes(routes!(
            collection::history_preference,
            collection::update_history_preference
        ))
        .routes(routes!(collection::delete_history))
}

fn player_routes<S: Clone + Send + Sync + 'static>(router: OpenApiRouter<S>) -> OpenApiRouter<S> {
    router
        .routes(routes!(player::inspect))
        .routes(routes!(player::claim))
        .routes(routes!(player::submit))
        .routes(routes!(player::queue))
        .routes(routes!(player::audiobooks::prepare))
        .routes(routes!(player::audiobooks::cancel))
        .routes(routes!(player::observations::state))
        .routes(routes!(player::observations::position))
}

pub fn openapi() -> openapi::OpenApi {
    api_routes().into_openapi()
}

pub fn router(services: Services) -> Router {
    router_with_config(services, Config::default())
}

pub fn router_with_config(services: Services, config: Config) -> Router {
    application(services, config, None, Hosts::default())
}

pub fn router_with_player(
    services: Services,
    config: Config,
    player: hito_playback::Player,
) -> Router {
    application(services, config, Some(player), Hosts::default())
}

pub fn router_with_host(
    services: Services,
    config: Config,
    player: Option<hito_playback::Player>,
    folders: Arc<dyn HostFolders>,
) -> Router {
    let hosts = Hosts {
        folders: Some(folders),
        ..Hosts::default()
    };
    application(services, config, player, hosts)
}

#[derive(Default)]
pub struct Hosts {
    pub folders: Option<Arc<dyn HostFolders>>,
    pub browser: Option<Arc<dyn HostBrowser>>,
    pub place: Option<Arc<dyn HostPlace>>,
}

pub fn router_with_hosts(
    services: Services,
    config: Config,
    player: Option<hito_playback::Player>,
    hosts: Hosts,
) -> Router {
    application(services, config, player, hosts)
}

pub fn native_player_router(
    player: hito_playback::Player,
    identity: player::identity::PlayerIdentity,
) -> Router {
    let (router, _) = player_routes(OpenApiRouter::<()>::new()).split_for_parts();
    router
        .layer(axum::extract::DefaultBodyLimit::max(262144))
        .layer(Extension(player::Playback::new(Some(player))))
        .layer(Extension(identity))
        .layer(middleware::from_fn(telemetry::request))
}

pub fn loopback_return_router(services: Services, config: Config) -> Router {
    api::loopback_return::router()
        .layer(middleware::from_fn_with_state(
            security::Security::new(config),
            security::browser_security,
        ))
        .layer(middleware::from_fn(telemetry::request))
        .with_state(services)
}

fn application(
    services: Services,
    config: Config,
    player: Option<hito_playback::Player>,
    hosts: Hosts,
) -> Router {
    let (api, document) = api_routes().split_for_parts();
    Router::new()
        .route("/", get(inertia::page))
        .route("/library", get(inertia::page))
        .route("/home", get(inertia::page))
        .route("/search", get(inertia::page))
        .route("/discover", get(inertia::page))
        .route("/genres", get(inertia::page))
        .route("/podcasts", get(inertia::page))
        .route("/podcasts/{id}", get(inertia::page))
        .route("/albums", get(inertia::page))
        .route("/albums/{id}", get(inertia::page))
        .route("/albums/{id}/details", get(inertia::page))
        .route("/artists", get(inertia::page))
        .route("/artists/{id}", get(inertia::page))
        .route("/artist-groups/{id}", get(inertia::page))
        .route(
            "/artist-groups/{id}/releases/{release_group}",
            get(inertia::page),
        )
        .route("/recordings/{id}", get(inertia::page))
        .route("/likes", get(inertia::page))
        .route("/history", get(inertia::page))
        .route("/settings", get(inertia::page))
        .route("/queue", get(inertia::page))
        .route("/playlists", get(inertia::page))
        .route("/playlists/{id}", get(inertia::page))
        .route("/audiobooks", get(inertia::page))
        .route("/audiobooks/{id}", get(inertia::page))
        .nest_service(
            "/assets",
            tower_http::services::ServeDir::new(config.web_dir.join("assets")),
        )
        .merge(crate::web_assets::router())
        .merge(api)
        .fallback(inertia::fallback)
        .layer(axum::extract::DefaultBodyLimit::max(262144))
        .layer(Extension(Arc::new(document)))
        .layer(Extension(config.clone()))
        .layer(Extension(player::Playback::new(player)))
        .layer(Extension(player::identity::PlayerIdentity(Arc::new(
            player::identity::AccountIdentity(services.clone()),
        ))))
        .layer(Extension(HostFolderAccess(hosts.folders)))
        .layer(Extension(HostBrowserAccess(hosts.browser)))
        .layer(Extension(HostPlaceAccess(hosts.place)))
        .layer(middleware::from_fn_with_state(
            security::Security::new(config),
            security::browser_security,
        ))
        .layer(middleware::from_fn(telemetry::request))
        .with_state(services)
}
