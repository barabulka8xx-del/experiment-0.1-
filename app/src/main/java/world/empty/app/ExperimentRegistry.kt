package world.empty.app

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ExperimentRecord(val id: String, val name: String, val modelId: String, val createdAt: Long)

class ExperimentRegistry(context: Context) {
    private val prefs = context.getSharedPreferences("empty_world_registry", Context.MODE_PRIVATE)
    fun all(): List<ExperimentRecord> {
        val array = try { JSONArray(prefs.getString("items", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            if (id.isBlank()) null else ExperimentRecord(id, item.optString("name", "Эксперимент"),
                item.optString("model", GeminiApi.MODEL_ID), item.optLong("created"))
        }
    }
    fun add(name: String, modelId: String): ExperimentRecord {
        val record = ExperimentRecord(UUID.randomUUID().toString(), name.trim().ifBlank { "Новый эксперимент" }, modelId, System.currentTimeMillis())
        val items = all() + record
        val array = JSONArray()
        items.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("model", it.modelId).put("created", it.createdAt)) }
        prefs.edit().putString("items", array.toString()).apply()
        return record
    }
    fun remove(id: String) {
        val array = JSONArray()
        all().filterNot { it.id == id }.forEach { array.put(JSONObject().put("id", it.id).put("name", it.name).put("model", it.modelId).put("created", it.createdAt)) }
        prefs.edit().putString("items", array.toString()).apply()
    }
}

@Composable
fun ExperimentHome(
 experiments:List<ExperimentRecord>,activeTab:Boolean,busy:Boolean,message:String,
 onCreate:(String,String,String)->Unit,onSelect:(ExperimentRecord)->Unit,onSettings:()->Unit,onExperiments:()->Unit
){
 var showCreate by remember{mutableStateOf(false)}
 val p=EmptyWorldPalette
 Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=18.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
    Text("EMPTY WORLD",color=p.gold,style=MaterialTheme.typography.titleLarge)
    Text("ЛАБОРАТОРИЯ · ОДИН ИИ · V1",color=p.muted,style=MaterialTheme.typography.labelSmall)
   }
   MattePill("0.6",highlighted=true)
  }
  HorizontalDivider(color=p.border)
  Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal=18.dp,vertical=20.dp).animateContentSize()){
   MatteCard(selected=true){
    Row(verticalAlignment=Alignment.CenterVertically){
     Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
      Text(if(activeTab)"ЛИЧНАЯ ЛАБОРАТОРИЯ" else "КОНТРОЛЬ СРЕДЫ",color=p.gold,style=MaterialTheme.typography.labelSmall)
      Text(if(activeTab)"Создай собственный мир" else "Всё под контролем",color=p.text,style=MaterialTheme.typography.titleLarge)
      Text(if(activeTab)"Изолированный Linux-компьютер, один ИИ и его собственная история." else "Безопасность ключей, отдельные среды и локальные данные.",color=p.muted,style=MaterialTheme.typography.bodySmall)
     }
     Surface(color=p.elevated,shape=RoundedCornerShape(18.dp)){Icon(Icons.Outlined.Science,null,tint=p.gold,modifier=Modifier.padding(14.dp).size(30.dp))}
    }
   }
   Spacer(Modifier.height(16.dp))
   Text(if(activeTab)"Эксперименты" else "Параметры приложения",color=p.text,style=MaterialTheme.typography.headlineMedium)
   Text(if(activeTab)"Каждая среда — отдельный компьютер, память и API-доступ одного ИИ." else "Безопасность, изоляция и устройство виртуального мира.",color=p.muted,style=MaterialTheme.typography.bodyMedium)
   Spacer(Modifier.height(20.dp))
   if(activeTab){
    Button(onClick={showCreate=true},modifier=Modifier.fillMaxWidth().height(54.dp),shape=RoundedCornerShape(16.dp),
     colors=ButtonDefaults.buttonColors(containerColor=p.gold,contentColor=Color(0xFF17130A))){
     Icon(Icons.Outlined.Add,null);Spacer(Modifier.width(9.dp));Text("Создать эксперимент",style=MaterialTheme.typography.titleSmall)
    }
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
     Text("СОХРАНЁННЫЕ МИРЫ",color=p.muted,style=MaterialTheme.typography.labelSmall)
     Spacer(Modifier.weight(1f));Text(experiments.size.toString().padStart(2,'0'),color=p.gold,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
    }
    Spacer(Modifier.height(10.dp))
    if(experiments.isEmpty()){
     MatteCard{
      Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
       Icon(Icons.Outlined.Science,null,tint=p.gold,modifier=Modifier.size(34.dp))
       Text("Здесь пока пусто",color=p.text,style=MaterialTheme.typography.titleLarge)
       Text("Создай первый мир. Укажи API-ключ Google AI Studio, загрузи реальный список доступных моделей и пройди проверку подключения.",color=p.muted,style=MaterialTheme.typography.bodyMedium)
      }
     }
    }else{
     LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=16.dp)){
      items(experiments,key={it.id}){item->
       MatteCard(modifier=Modifier.clickable{onSelect(item)}){
        Row(verticalAlignment=Alignment.CenterVertically){
         Surface(color=p.elevated,shape=RoundedCornerShape(14.dp)){Icon(Icons.Outlined.Science,null,tint=p.gold,modifier=Modifier.padding(13.dp).size(25.dp))}
         Spacer(Modifier.width(13.dp))
         Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
          Text(item.name,color=p.text,style=MaterialTheme.typography.titleMedium)
          Text(item.modelId,color=p.muted,style=MaterialTheme.typography.bodySmall)
          Text("ОТКРЫТЬ КОМПЬЮТЕР",color=p.gold,style=MaterialTheme.typography.labelSmall)
         }
         Text("›",color=p.muted,style=MaterialTheme.typography.headlineMedium)
        }
       }
      }
     }
    }
   }else{
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(11.dp)){
     HomeInfoCard("Защита API","Ключи экспериментов шифруются AES-GCM с ключом Android Keystore. Секрет не включается в контекст модели.")
     HomeInfoCard("Изоляция миров","Linux, заметки, история, MAX, настройки модели и учёт токенов разделены между экспериментами.")
     HomeInfoCard("Архитектура V1","Внутри каждого эксперимента работает один ИИ и его виртуальный компьютер. Мультиагентность относится к V2.")
     HomeInfoCard("Хранилище","Лимит EMPTY WORLD — 35 ГБ внутри памяти приложения, а не дополнительное место на телефоне.")
    }
   }
   androidx.compose.animation.AnimatedVisibility(visible=message.isNotBlank(),enter=androidx.compose.animation.fadeIn()+androidx.compose.animation.expandVertically(),exit=androidx.compose.animation.fadeOut()+androidx.compose.animation.shrinkVertically()){
    MatteCard{Text(message,color=p.warning,style=MaterialTheme.typography.bodySmall)}
   }
  }
  NavigationBar(containerColor=p.surface,contentColor=p.text,tonalElevation=0.dp){
   NavigationBarItem(selected=activeTab,onClick=onExperiments,icon={Icon(Icons.Outlined.Science,null)},label={Text("Миры")},
    colors=NavigationBarItemDefaults.colors(selectedIconColor=p.gold,selectedTextColor=p.gold,indicatorColor=p.elevated,unselectedIconColor=p.muted,unselectedTextColor=p.muted))
   NavigationBarItem(selected=!activeTab,onClick=onSettings,icon={Icon(Icons.Outlined.Settings,null)},label={Text("Общие")},
    colors=NavigationBarItemDefaults.colors(selectedIconColor=p.gold,selectedTextColor=p.gold,indicatorColor=p.elevated,unselectedIconColor=p.muted,unselectedTextColor=p.muted))
  }
 }
 if(showCreate)CreateExperimentDialog(busy,message,{if(!busy)showCreate=false},onCreate)
}

@Composable
private fun HomeInfoCard(title:String,body:String){
 val p=EmptyWorldPalette
 MatteCard{
  Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
   Text(title,color=p.gold,style=MaterialTheme.typography.titleMedium)
   Text(body,color=p.muted,style=MaterialTheme.typography.bodySmall)
  }
 }
}

@Composable
private fun CreateExperimentDialog(busy:Boolean,serverMessage:String,onDismiss:()->Unit,onCreate:(String,String,String)->Unit){
 var name by remember{mutableStateOf("")}
 var token by remember{mutableStateOf("")}
 var model by remember{mutableStateOf("")}
 var showToken by remember{mutableStateOf(false)}
 var discovering by remember{mutableStateOf(false)}
 var expanded by remember{mutableStateOf(false)}
 var models by remember{mutableStateOf(emptyList<GeminiModelInfo>())}
 var discoveryMessage by remember{mutableStateOf("Укажи ключ, чтобы получить модели, доступные именно твоему проекту.")}
 val scope=rememberCoroutineScope()
 val p=EmptyWorldPalette
 Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
  Surface(Modifier.fillMaxWidth().padding(horizontal=14.dp).widthIn(max=520.dp).heightIn(max=780.dp).imePadding(),
   color=p.surface.copy(alpha=0.96f),shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,p.border),shadowElevation=24.dp){
   Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
    Row(verticalAlignment=Alignment.CenterVertically){
     Column(Modifier.weight(1f)){Text("Новый эксперимент",color=p.text,style=MaterialTheme.typography.headlineSmall);Text("Создание изолированного компьютера ИИ",color=p.muted,style=MaterialTheme.typography.bodySmall)}
     TextButton(onClick=onDismiss,enabled=!busy){Text("Закрыть",color=p.muted)}
    }
    OutlinedTextField(value=name,onValueChange={name=it},modifier=Modifier.fillMaxWidth(),label={Text("Название мира")},placeholder={Text("Например, Мир №1")},singleLine=true,shape=RoundedCornerShape(14.dp))
    OutlinedTextField(value=token,onValueChange={token=it},modifier=Modifier.fillMaxWidth(),label={Text("API-ключ Google AI Studio")},singleLine=true,
     visualTransformation=if(showToken)VisualTransformation.None else PasswordVisualTransformation(),
     keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
     trailingIcon={TextButton(onClick={showToken=!showToken}){Text(if(showToken)"Скрыть" else "Показать")}},shape=RoundedCornerShape(14.dp))
    OutlinedButton(onClick={
     scope.launch{
      discovering=true;discoveryMessage="Получаем каталог моделей из Google…"
      try{models=GeminiApi.listModels(token.trim());if(models.isEmpty())discoveryMessage="Нет моделей с поддержкой generateContent."
       else{if(model !in models.map{it.id})model=models.first().id;discoveryMessage="Получено моделей: ${models.size}. Это ответ API."}
      }catch(e:Exception){discoveryMessage="Ошибка получения моделей: ${e.message?: "сетевая ошибка"}"}
      finally{discovering=false}
     }
    },enabled=token.isNotBlank()&&!discovering&&!busy,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp)){
     Text(if(discovering)"Загрузка списка…" else "Получить доступные модели")
    }
    Box{
     OutlinedButton(onClick={expanded=true},enabled=models.isNotEmpty()&&!busy,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp)){
      Text(if(model.isBlank())"Выбрать модель" else model,color=p.text)
     }
     DropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){
      models.forEach{option->DropdownMenuItem(text={Column{Text(option.displayName);Text(option.id,color=p.muted,style=MaterialTheme.typography.labelSmall)}},onClick={model=option.id;expanded=false})}
     }
    }
    Text(discoveryMessage,color=if(discoveryMessage.startsWith("Ошибка"))p.error else p.muted,style=MaterialTheme.typography.bodySmall)
    if(serverMessage.isNotBlank())Text(serverMessage,color=p.error,style=MaterialTheme.typography.bodySmall)
    Surface(color=p.elevated,shape=RoundedCornerShape(14.dp)){
     Text("Перед созданием приложение выполнит настоящий тестовый запрос к выбранной модели. Ключ сохранится только после успешной проверки.",Modifier.padding(13.dp),color=p.muted,style=MaterialTheme.typography.bodySmall)
    }
    Button(onClick={onCreate(name,token,model)},enabled=!busy&&token.isNotBlank()&&model.isNotBlank(),modifier=Modifier.fillMaxWidth().height(52.dp),shape=RoundedCornerShape(14.dp),colors=ButtonDefaults.buttonColors(containerColor=p.gold,contentColor=Color(0xFF17130A))){
     Text(if(busy)"Проверка API…" else "Проверить API и создать")
    }
   }
  }
 }
}
