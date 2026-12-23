package world.empty.app

import androidx.compose.foundation.BorderStroke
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
fun ProfileScreen(onBack:()->Unit){
 val context=LocalContext.current
 val linux=remember{LinuxEnvironment(context)}
 val scope=rememberCoroutineScope()
 var output by remember{mutableStateOf(linux.readinessReport())}
 var busy by remember{mutableStateOf(false)}
 var installed by remember{mutableStateOf(linux.installedPackages())}
 val p=EmptyWorldPalette
 val catalog=listOf(
  "python3" to "Python 3 · скрипты и автоматизация",
  "python3-pip" to "pip · менеджер Python-пакетов",
  "git" to "Git · контроль версий",
  "nano" to "Nano и Vim · редакторы",
  "build-essential" to "C/C++ · компиляторы и сборка",
  "nodejs" to "Node.js · среда JavaScript",
  "npm" to "npm · менеджер пакетов Node",
  "htop" to "htop · монитор процессов",
  "unzip" to "unzip · ZIP-архивы"
 )
 Column(Modifier.fillMaxSize().background(p.background).statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
  TextButton(onClick=onBack){Text("← Назад",color=p.muted)}
  Text("Инструменты Linux",color=p.text,style=MaterialTheme.typography.headlineMedium)
  Text("Пакеты Debian APT · управление установленными инструментами",color=p.muted,style=MaterialTheme.typography.bodySmall)
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),colors=CardDefaults.cardColors(containerColor=p.surface),border=BorderStroke(1.dp,p.border)){
   Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Row(verticalAlignment=Alignment.CenterVertically){
     Column(Modifier.weight(1f)){Text("DEBIAN ARM64",color=p.muted,style=MaterialTheme.typography.labelSmall);Text(if(linux.isInstalled())"Среда активна" else "Среда не установлена",color=if(linux.isInstalled())p.success else p.error,style=MaterialTheme.typography.titleLarge)}
     Text("${installed.size} пакетов",color=p.gold,fontFamily=FontFamily.Monospace)
    }
    Text("Фактический размер rootfs: ${"%.1f".format(linux.storageBytes()/1048576.0)} МБ",color=p.muted,style=MaterialTheme.typography.bodySmall)
    Button(enabled=linux.isInstalled()&&!busy,onClick={
     scope.launch{busy=true;output="APT: обновление индексов…";try{output=linux.updatePackages();installed=linux.installedPackages()}catch(e:Exception){output="Ошибка: ${e.message?: "неизвестная ошибка"}"}finally{busy=false}}
    },modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=p.gold,contentColor=Color(0xFF17130A))){
     Text(if(busy)"Выполняется…" else "Обновить индексы и пакеты")
    }
   }
  }
  Text("КАТАЛОГ ПАКЕТОВ",color=p.muted,style=MaterialTheme.typography.labelSmall)
  catalog.forEach{(pkg,title)->
   Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=p.surface),border=BorderStroke(1.dp,p.border)){
    Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
     Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
      Text(title,color=p.text,style=MaterialTheme.typography.titleSmall)
      Text(pkg,color=p.muted,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)
      Text(if(pkg in installed)"УСТАНОВЛЕНО" else "НЕ УСТАНОВЛЕНО",color=if(pkg in installed)p.success else p.muted,style=MaterialTheme.typography.labelSmall)
     }
     if(pkg in installed){
      OutlinedButton(enabled=!busy,onClick={
       scope.launch{busy=true;output="APT: удаление $pkg…";try{output=linux.removePackages(listOf(pkg));installed=linux.installedPackages()}catch(e:Exception){output="Ошибка: ${e.message?: "неизвестная ошибка"}"}finally{busy=false}}
      }){Text("Удалить")}
     }else{
      Button(enabled=linux.isInstalled()&&!busy,onClick={
       scope.launch{busy=true;output="APT: установка $pkg…";try{output=linux.installPackages(listOf(pkg));installed=linux.installedPackages()}catch(e:Exception){output="Ошибка: ${e.message?: "неизвестная ошибка"}"}finally{busy=false}}
      },colors=ButtonDefaults.buttonColors(containerColor=p.gold,contentColor=Color(0xFF17130A))){Text("Установить")}
     }
    }
   }
  }
  Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),colors=CardDefaults.cardColors(containerColor=p.elevated),border=BorderStroke(1.dp,p.border)){
   Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
    Text("РЕЗУЛЬТАТ APT",color=p.gold,style=MaterialTheme.typography.labelSmall)
    Text(output,color=p.text,fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.bodySmall)
    Text("Размер загрузки и зависимостей рассчитывает сам APT из текущих репозиториев. Фиктивные размеры не показываются.",color=p.muted,style=MaterialTheme.typography.labelSmall)
   }
  }
 }
}
