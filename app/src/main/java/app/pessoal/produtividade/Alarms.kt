package app.pessoal.produtividade

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import java.time.Instant
import java.time.ZoneId

internal object Alerts {
    private const val NORMAL="lembretes_v1"
    private const val ALARM="alarmes_v1"
    private fun manager(c:Context)=c.getSystemService(AlarmManager::class.java)!!
    private fun notifications(c:Context)=c.getSystemService(NotificationManager::class.java)!!
    fun channels(c:Context){val nm=notifications(c);nm.createNotificationChannel(NotificationChannel(NORMAL,"Lembretes",NotificationManager.IMPORTANCE_HIGH));nm.createNotificationChannel(NotificationChannel(ALARM,"Alarmes e foco",NotificationManager.IMPORTANCE_HIGH).apply{enableVibration(true);setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())})}
    fun exact(c:Context)=Build.VERSION.SDK_INT<31 || manager(c).canScheduleExactAlarms()
    private fun action(c:Context,id:String,a:String,time:Long=0):PendingIntent=PendingIntent.getBroadcast(c,0,Intent(c,AlarmReceiver::class.java).apply{action=a;data=Uri.Builder().scheme("produtividade").authority(a).appendPath(id).apply{if(a=="snooze"||a=="done")appendPath(time.toString())}.build();putExtra("id",id);putExtra("time",time)},PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun open(c:Context)=PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java).apply{flags=Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP;putExtra("agenda",true)},PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun dismiss(c:Context,id:String){notifications(c).cancel(id,1)}
    fun cancel(c:Context,id:String){manager(c).cancel(action(c,id,"fire"));manager(c).cancel(action(c,id,"snoozeFire"));dismiss(c,id)}
    fun schedule(c:Context,x:Item){val am=manager(c);for((type,time) in listOf("fire" to x.time,"snoozeFire" to x.snooze)){am.cancel(action(c,x.id,type));if(x.done||time<=0)continue;val t=maxOf(time,System.currentTimeMillis()+1000);val pi=action(c,x.id,type,time);try{if(exact(c)){if(x.alarm&&x.kind!="focus")am.setAlarmClock(AlarmManager.AlarmClockInfo(t,open(c)),pi)else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi)}else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi)}catch(_:SecurityException){am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,t,pi)}}}
    fun restore(c:Context){Store(c).use{db->db.timed().forEach{schedule(c,it)}}}
    fun notify(c:Context,x:Item,expected:Long){channels(c);if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val n=Notification.Builder(c,if(x.alarm||x.kind=="focus")ALARM else NORMAL).setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(x.title).setContentText(x.notes.ifBlank{if(x.kind=="focus")"Sessão de foco concluída" else "Está na hora!"}).setStyle(Notification.BigTextStyle().bigText(x.notes.ifBlank{"Está na hora!"})).setCategory(if(x.alarm)Notification.CATEGORY_ALARM else Notification.CATEGORY_REMINDER).setAutoCancel(true).setContentIntent(open(c)).addAction(Notification.Action.Builder(null,"Adiar 10 min",action(c,x.id,"snooze",expected)).build()).addAction(Notification.Action.Builder(null,"Concluir",action(c,x.id,"done",expected)).build()).build()
        notifications(c).notify(x.id,1,n)
    }
}
class AlarmReceiver:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){val id=intent.getStringExtra("id")?:return;Store(context).use{db->val x=db.get(id)?:return;val expected=intent.getLongExtra("time",0);when(intent.action){
    "fire","snoozeFire"->{val snoozed=intent.action=="snoozeFire";if(x.done||expected<=0||(if(snoozed)x.snooze else x.time)!=expected)return;val next=if(snoozed)x.time else nextReminder(x,System.currentTimeMillis());val updated=x.copy(time=next,repeatAnchor=if(x.repeat!="none"&&x.repeatAnchor==0L)x.time else x.repeatAnchor,snooze=if(snoozed)0 else x.snooze,lastFire=expected,done=x.kind=="focus",due=if(x.kind=="reminder"&&next>0)Instant.ofEpochMilli(next).atZone(ZoneId.systemDefault()).toLocalDate().toString()else x.due);db.save(updated);Alerts.schedule(context,updated);Alerts.notify(context,x,expected)}
    "snooze"->{if(expected<=0||x.lastFire!=expected)return;val updated=x.copy(snooze=System.currentTimeMillis()+600000,done=false,lastFire=0);db.save(updated);Alerts.dismiss(context,id);Alerts.schedule(context,updated)}
    "done"->{if(expected<=0||x.lastFire!=expected)return;val updated=if(x.repeat=="none"||x.kind=="task")x.copy(done=true,time=0,snooze=0,lastFire=0)else x.copy(snooze=0,lastFire=0);db.save(updated);Alerts.dismiss(context,id);Alerts.schedule(context,updated)}
}}}}
class RestoreReceiver:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){Alerts.restore(context)}}
