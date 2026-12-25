use super::PageRequest;
use crate::error::ApiResult;
use crate::inertia::props::*;

const HOME_ARTISTS: i64 = 20;

pub(super) async fn home(request: PageRequest<'_>) -> ApiResult<PageProps> {
    let home = request
        .when("home", async {
            Ok(request.services.collection.home(request.actor).await?)
        })
        .await?;
    let artists = request
        .when("artists", async {
            Ok(HomeArtists {
                items: request
                    .services
                    .catalog
                    .first_artists(request.actor, HOME_ARTISTS)
                    .await?,
            })
        })
        .await?;
    Ok(PageProps::Home(HomePageProps {
        shared: request.shared,
        home,
        artists,
    }))
}
