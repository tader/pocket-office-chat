package nl.tader.chat

import nl.tader.toolkit.Ui
import nl.tader.toolkit.PocketEmoji
import org.json.JSONArray
import org.json.JSONObject

internal fun reactionEmojiLabel(value:String):String=PocketEmoji.normalize(value)

internal fun reactionDetails(reactions:JSONArray):String=(0 until reactions.length()).mapNotNull{n->
 val r=reactions.optJSONObject(n)?:return@mapNotNull null
 val emoji=r.optString("emoji").takeIf{it.isNotBlank()}?:return@mapNotNull null
 val users=r.optJSONArray("users")?:r.optJSONArray("reactors")
 val names=if(users==null)emptyList()else(0 until users.length()).mapNotNull{i->when(val user=users.opt(i)){is String->user.takeIf{it.isNotBlank()};is JSONObject->listOf("displayName","name").firstNotNullOfOrNull{key->user.optString(key).takeIf{it.isNotBlank()&&it!="null"}};else->null}}
 val count=if(r.has("count")&&!r.isNull("count"))" · "+r.optInt("count")else if(users!=null&&users.length()>0)" · "+Ui.format("%1\$d bekend",users.length())else ""
 val incomplete=users!=null&&(r.optBoolean("usersComplete",false).not()||names.size<users.length()||(!r.isNull("count")&&r.optInt("count")>names.size))
 val people=if(names.isEmpty())listOfNotNull(if(r.optBoolean("me",false))Ui.text("Jij")else null,Ui.text("Namen niet beschikbaar bij deze chatdienst")).joinToString(" · ")else names.joinToString(", ")+(if(incomplete)"\n"+Ui.text("Niet alle namen zijn beschikbaar")else "")
 reactionEmojiLabel(emoji)+count+"\n"+people
}.joinToString("\n\n")
