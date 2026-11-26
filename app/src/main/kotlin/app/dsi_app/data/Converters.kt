package app.dsi_app.data

import androidx.room.TypeConverter
import app.dsi_app.core.dsi.publish.PostState
import app.dsi_app.core.dsi.rss.SigStatus

class Converters {
    @TypeConverter fun postStateToString(s: PostState): String = s.name
    @TypeConverter fun stringToPostState(s: String): PostState = PostState.valueOf(s)
    @TypeConverter fun sigToString(s: SigStatus): String = s.name
    @TypeConverter fun stringToSig(s: String): SigStatus = SigStatus.valueOf(s)
    @TypeConverter fun feedStatusToString(s: FeedStatus): String = s.name
    @TypeConverter fun stringToFeedStatus(s: String): FeedStatus = FeedStatus.valueOf(s)
    @TypeConverter fun kindToString(k: ContactKind): String = k.name
    @TypeConverter fun stringToKind(s: String): ContactKind = ContactKind.valueOf(s)
    @TypeConverter fun statusToString(s: IdentityStatus): String = s.name
    @TypeConverter fun stringToStatus(s: String): IdentityStatus = IdentityStatus.valueOf(s)
}
