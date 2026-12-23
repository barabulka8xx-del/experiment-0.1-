package world.empty.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun LinuxScreen(onBack:()->Unit){
 val context=LocalContext.current
 val linux=remember{LinuxEnvironment(context)}
 val scope=rememberCoroutineScope()
 var installed by remember{mutableStateOf(linux.isInstalled())}
 var command by remember{mutableStateOf("uname -a && cat /etc/os-release")}
 var output by remember{mutableStateOf("Проверка Debian rootfs…")}
 var busy by remember{mutableStateOf(false)}
 var selectedProfile by remember{mutableStateOf("minimal")}
 var showExtras by remember{mutableStateOf(false)}
 val p=EmptyWorldPalette
 if(showExtras){ProfileScreen(onBack={showExtras=false});return}
 Column(Modifier.fillMaxSize().background(p.background).statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(13.dp)){
  Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
   TextButton(onClick=onBack){Text("← Назад",color=p.muted)}
   Spacer(Modifier.weight(1f))
   Text("LINUX · 0.6",color=p.gold,style=MaterialTheme.typography.labelMedium)
  }
  Text("Linux-среда",color=p.text,style=MaterialTheme.typography.headlineMedium)
  Text("Debian ARM64 · PRoot · процессор Android",color=p.muted,style=MaterialTheme.typography.bodySmall)
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=p.surface),border=androidx.compose.foundation.BorderStroke(1.dp,p.border)){
   Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Text("СОСТОЯНИЕ ROOTFS",color=p.muted,style=MaterialTheme.typography.labelSmall)
    Text(if(installed)"DEBIAN УСТАНОВЛЕН" else "DEBIAN НЕ УСТАНОВЛЕН",color=if(installed)p.success else p.error,style=MaterialTheme.typography.titleLarge)
    Text("Фактический размер: ${"%.1f".format(linux.storageBytes()/1048576.0)} МБ",color=p.muted,fontFamily=FontFamily.Monospace)
    Text("Движок PRoot: ${if(linux.engineAvailable())"доступен" else "не найден"}",color=p.muted,style=MaterialTheme.typography.bodySmall)
   }
  }
  if(!installed){
   Text("Выбери базовый комплект",color=p.text,style=MaterialTheme.typography.titleLarge)
   listOf(Triple("minimal","Минимальный · около 250 МБ","Базовая оболочка, сеть и сертификаты."),Triple("standard","Стандартный · около 500 МБ","Системная диагностика и архиваторы."),Triple("extended","Расширенный · около 1 ГБ","Расширенный набор системных инструментов.")).forEach{(id,title,desc)->
    Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(17.dp),colors=CardDefaults.cardColors(containerColor=if(selectedProfile==id)p.elevated else p.surface),border=androidx.compose.foundation.BorderStroke(if(selectedProfile==id)1.5.dp else 1.dp,if(selectedProfile==id)p.gold else p.border)){
     Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically){
      RadioButton(selected=selectedProfile==id,onClick={selectedProfile=id},colors=RadioButtonDefaults.colors(selectedColor=p.gold))
      Column(Modifier.weight(1f)){Text(title,color=p.text,style=MaterialTheme.typography.titleSmall);Text(desc,color=p.muted,style=MaterialTheme.typography.bodySmall)}
     }
    }
   }
   Button(enabled=!busy&&linux.engineAvailable(),onClick={
    scope.launch{
     busy=true;output="Подготовка загрузки Debian…"
     try{
      linux.install{output=it}
      val pkgs=when(selectedProfile){
       "standard"->listOf("ca-certificates","curl","wget","iproute2","iputils-ping","dnsutils","procps","unzip","zip","less","file")
       "extended"->listOf("ca-certificates","curl","wget","iproute2","iputils-ping","dnsutils","procps","unzip","zip","less","file","psmisc","lsof","tree","rsync","strace")
       else->listOf("ca-certificates","curl","wget","iproute2","iputils-ping")
      }
      output="Установка базовых пакетов…";linux.installPackages(pkgs);installed=true;showExtras=true
     }catch(e:Exception){output="Ошибка установки: ${e.message?: "неизвестная ошибка"}"}
     finally{busy=false}
    }
   },modifier=Modifier.fillMaxWidth().height(52.dp),colors=ButtonDefaults.buttonColors(containerColor=p.gold,contentColor=Color(0xFF17130A))){
    Text(if(busy)"Установка…" else "Установить Linux")
   }
   if(!linux.engineAvailable())Text("PRoot engine отсутствует в APK. Требуется arm64 native build.",color=p.error)
  }else{
   Text("Терминал команд",color=p.text,style=MaterialTheme.typography.titleLarge)
   OutlinedTextField(value=command,onValueChange={command=it},modifier=Modifier.fillMaxWidth(),label={Text("Команда Debian")},minLines=2,shape=RoundedCornerShape(14.dp))
   Button(enabled=!busy&&command.isNotBlank(),onClick={
    scope.launch{busy=true;try{output=linux.run(command)}catch(e:Exception){output="Ошибка: ${e.message}"}finally{busy=false}}
   },modifier=Modifier.fillMaxWidth().height(50.dp)){Text(if(busy)"Выполняется…" else "Выполнить")}
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),colors=CardDefaults.cardColors(containerColor=p.surface),border=androidx.compose.foundation.BorderStroke(1.dp,p.border)){
   Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
    Text("ВЫВОД ТЕРМИНАЛА",color=p.gold,style=MaterialTheme.typography.labelSmall)
    Text(output,color=p.text,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
   }
  }
  Text("Это Debian userspace поверх ядра Android, а не отдельная виртуальная машина с собственным ядром.",color=p.muted,style=MaterialTheme.typography.labelSmall)
 }
}
