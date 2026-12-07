package app.pessoal.produtividade

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity:Activity(){
    private val prefs by lazy { getSharedPreferences("appearance",MODE_PRIVATE) }
    private var dark=false
    private val navy get()=if(dark)0xffF1F3F7.toInt() else 0xff202630.toInt()
    private val gold get()=if(dark)0xffA0B6FF.toInt() else 0xff365FA8.toInt()
    private val pale get()=if(dark)0xff252D3B.toInt() else 0xffEDF0F5.toInt()
    private val white get()=if(dark)0xff191F29.toInt() else Color.WHITE
    private val black get()=navy
    private val muted get()=if(dark)0xffA6B0C0.toInt() else 0xff626D7D.toInt()
    private val page get()=if(dark)0xff10141B.toInt() else 0xffF8F9FB.toInt()
    private val edge get()=if(dark)0xff30394A.toInt() else 0xffE3E7ED.toInt()
    private val primary get()=if(dark)0xffA0B6FF.toInt() else 0xff202630.toInt()
    private val onPrimary get()=if(dark)0xff111A32.toInt() else Color.WHITE
    private fun themeIsDark()=when(prefs.getString("theme","system")){"dark"->true;"light"->false;else->resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK==android.content.res.Configuration.UI_MODE_NIGHT_YES}
    private fun systemBars(){window.statusBarColor=page;window.navigationBarColor=if(Build.VERSION.SDK_INT>=27)page else if(dark)page else 0xff202630.toInt();window.decorView.systemUiVisibility=if(dark)0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or (if(Build.VERSION.SDK_INT>=27)View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)}

    private var byParent:Map<String,List<Item>> = emptyMap()
    private var byId:Map<String,Item> = emptyMap()
    private var renderedTab=""
    private var mapState:TreeMapView.Camera?=null
    private var mapMoveMode=false
    private var mcp:LocalMcp?=null
    private val collapsedBranches=mutableSetOf<String>()
    private var pendingMapFocus:String?=null
    private lateinit var store:Store;private lateinit var body:LinearLayout;private lateinit var nav:LinearLayout
    private var rows=listOf<Item>();private var tab="Metas";private var root="raiz";private var folder="raiz";private var filter="Pendentes";private var search="";private var day=LocalDate.now();private var previousExact=false
    private val handler=Handler(Looper.getMainLooper());private var clock:TextView?=null;private var focusMinutes=25;private var focusTask="";private var taskLimit=100;private var currentScroll:ScrollView?=null;private var renderedKey=""
    private val tick=object:Runnable{override fun run(){if(tab=="Foco"){val f=rows.find{it.id=="focus-timer"};val ms=((f?.let{if(it.snooze>0)it.snooze else it.time}?:0L)-System.currentTimeMillis()).coerceAtLeast(0);val s=(ms+999)/1000;clock?.text=if(f!=null&&!f.done&&(f.time>0||f.snooze>0))String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)else String.format(Locale.ROOT,"%02d:00",focusMinutes);if(f!=null&&!f.done&&(f.time>0||f.snooze>0)&&ms==0L){val actual=store.get("focus-timer");if(actual?.done==true||actual?.time!=f.time||actual?.snooze!=f.snooze){render();return}};handler.postDelayed(this,1000)}}}
    override fun onCreate(state:Bundle?){dark=themeIsDark();setTheme(if(dark)R.style.AppThemeDark else R.style.AppTheme);super.onCreate(state);systemBars();focusMinutes=prefs.getInt("focusMinutes",25).coerceIn(1,240);store=Store(this);Alerts.channels(this);previousExact=Alerts.exact(this);Alerts.restore(this);if(state!=null){tab=state.getString("tab","Metas");root=state.getString("root","raiz");folder=state.getString("folder",root);filter=state.getString("filter","Pendentes");search=state.getString("search","");day=runCatching{LocalDate.parse(state.getString("day"))}.getOrDefault(LocalDate.now());focusMinutes=state.getInt("focusMinutes",focusMinutes).coerceIn(1,240);focusTask=state.getString("focusTask","")};if(intent.getBooleanExtra("agenda",false))tab="Agenda";render()}
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);if(intent.getBooleanExtra("agenda",false)){tab="Agenda";render()}}
    override fun onResume(){super.onResume();if(::store.isInitialized){if(themeIsDark()!=dark){recreate();return};val now=Alerts.exact(this);if(now&&!previousExact)Alerts.restore(this);previousExact=now;render()}}
    override fun onPause(){handler.removeCallbacks(tick);super.onPause()}
    override fun onStop(){mcp?.close();mcp=null;window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);super.onStop()}
    override fun onDestroy(){mcp?.close();handler.removeCallbacks(tick);store.close();super.onDestroy()}
    override fun onSaveInstanceState(out:Bundle){out.putString("tab",tab);out.putString("root",root);out.putString("folder",folder);out.putString("filter",filter);out.putString("search",search);out.putString("day",day.toString());out.putInt("focusMinutes",focusMinutes);out.putString("focusTask",focusTask);super.onSaveInstanceState(out)}
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun shape(c:Int,r:Int=14,stroke:Int?=null)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat();if(stroke!=null)setStroke(dp(1),stroke)}
    private fun ripple(c:Int,r:Int=14)=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x227398CA),shape(c,r),shape(Color.WHITE,r))
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun line()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun label(s:String,size:Float=14f,color:Int=navy,bold:Boolean=false)=TextView(this).apply{text=s;textSize=size;setTextColor(color);typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL);setPadding(0,dp(2),0,dp(2))}
    private fun button(s:String,primary:Boolean=false,click:()->Unit)=Button(this).apply{text=s;isAllCaps=false;textSize=14f;setTextColor(if(primary)onPrimary else navy);background=ripple(if(primary)this@MainActivity.primary else pale,18);minHeight=dp(48);minimumHeight=dp(48);setPadding(dp(12),dp(6),dp(12),dp(6));typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);stateListAnimator=null;setOnClickListener{click()}}
    private fun add(parent:LinearLayout,v:View,margin:Int=8){parent.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(margin)})}
    private fun card():LinearLayout=column().apply{background=shape(white,18,edge);setPadding(dp(14),dp(12),dp(14),dp(12))}
    private fun iconButton(icon:Int,description:String,primary:Boolean=false,action:()->Unit)=ImageButton(this).apply{setImageResource(icon);setColorFilter(if(primary)onPrimary else navy);background=ripple(if(primary)this@MainActivity.primary else pale,24);contentDescription=description;setPadding(dp(12),dp(12),dp(12),dp(12));scaleType=ImageView.ScaleType.CENTER_INSIDE;setOnClickListener{action()}}
    private fun compactIcon(parent:LinearLayout,icon:Int,description:String,primary:Boolean=false,action:()->Unit){parent.addView(iconButton(icon,description,primary,action),LinearLayout.LayoutParams(dp(48),dp(48)).apply{marginStart=dp(6)})}
    private fun section(s:String){add(body,label(s,12f,muted,true),6)}
    private fun pair(a:String,b:String,aa:()->Unit,bb:()->Unit):LinearLayout=line().apply{addView(button(a,true,aa),LinearLayout.LayoutParams(0,-2,1f).apply{marginEnd=dp(6)});addView(button(b,false,bb),LinearLayout.LayoutParams(0,-2,1f))}
    private fun title(s:String,sub:String){if(s!=tab&&s!="Checklists"&&s!="Tempo de foco")add(body,label(s,20f,navy,true),4);add(body,label(sub,13f,muted),12)}
    private fun say(s:String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    /** Shared, native bottom sheet with bounded scroll and keyboard support. */
    private fun sheet(title:String,subtitle:String?=null,content:View,saveLabel:String?=null,delete:(()->Unit)?=null,save:((Dialog)->Unit)?=null):Dialog{
        val d=Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val outer=column().apply{background=shape(white,26);setPadding(dp(20),dp(10),dp(20),dp(12))}
        val handle=View(this).apply{background=shape(edge,4)}
        outer.addView(handle,LinearLayout.LayoutParams(dp(36),dp(4)).apply{gravity=Gravity.CENTER_HORIZONTAL;bottomMargin=dp(12)})
        val heading=line()
        heading.addView(label(title,21f,navy,true),LinearLayout.LayoutParams(0,-2,1f))
        compactIcon(heading,R.drawable.ic_close,"Fechar painel"){d.dismiss()}
        add(outer,heading,4)
        if(subtitle!=null)add(outer,label(subtitle,13f,muted),10)
        outer.addView(content,LinearLayout.LayoutParams(-1,-2))
        if(saveLabel!=null){
            val footer=line()
            if(delete!=null){footer.addView(button("Excluir"){d.dismiss();delete()},LinearLayout.LayoutParams(-2,dp(48)).apply{marginEnd=dp(8)})}
            footer.addView(button(saveLabel,true){save?.invoke(d)},LinearLayout.LayoutParams(0,dp(48),1f))
            add(outer,footer,0)
        }
        d.setContentView(outer);d.setCanceledOnTouchOutside(true)
        d.window?.apply{setBackgroundDrawableResource(android.R.color.transparent);addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);setDimAmount(0.45f);setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)}
        return d
    }
    private fun showSheet(d:Dialog){d.show();d.window?.apply{setLayout(-1,-2);setGravity(Gravity.BOTTOM)}}
    private fun choices(title:String,options:List<String>,icons:List<Int> = emptyList(),selected:Int=-1,action:(Int)->Unit){
        val content=column();val scroll=object:ScrollView(this){override fun onMeasure(w:Int,h:Int){super.onMeasure(w,MeasureSpec.makeMeasureSpec(minOf(resources.displayMetrics.heightPixels*55/100,dp(460)),MeasureSpec.AT_MOST))}}
        scroll.addView(content)
        val d=sheet(title,content=scroll)
        options.forEachIndexed{i,option->
            val r=line().apply{background=ripple(if(i==selected)pale else white,14);minimumHeight=dp(52);setPadding(dp(10),dp(8),dp(10),dp(8));isFocusable=true;setOnClickListener{d.dismiss();action(i)}}
            r.addView(ImageView(this).apply{setImageResource(icons.getOrNull(i)?:R.drawable.ic_chevron);setColorFilter(if(i==selected)gold else muted);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(22),dp(22)).apply{marginEnd=dp(14)})
            r.addView(label(option,15f,navy,i==selected),LinearLayout.LayoutParams(0,-2,1f))
            if(i==selected)r.addView(label("✓",18f,gold,true))
            add(content,r,3)
        };showSheet(d)
    }
    private fun appearance(){
        val modes=listOf("system","light","dark");val names=listOf("Seguir sistema","Claro","Escuro")
        choices("Aparência",names,listOf(R.drawable.ic_phone,R.drawable.ic_sun,R.drawable.ic_moon),modes.indexOf(prefs.getString("theme","system"))){i->prefs.edit().putString("theme",modes[i]).apply();recreate()}
    }

    private fun render(){
        handler.removeCallbacks(tick)
        rows=store.all();byParent=rows.groupBy{it.parent};byId=rows.associateBy{it.id}
        val roots=rows.filter{it.kind=="goal"}
        if(roots.none{it.id==root}){root=roots.firstOrNull()?.id.orEmpty();mapState=null}
        if(folder !in subtree(rows,root))folder=root
        val key="$tab:$folder:$filter:$search:$day"
        val oldY=if(key==renderedKey)currentScroll?.scrollY?:0 else 0
        val transition=renderedTab!=tab
        if(transition&&tab=="Mapa"){mapState=null;mapMoveMode=false}
        renderedTab=tab;renderedKey=key;clock=null
        val base=column().apply{setBackgroundColor(page)}
        val header=line().apply{setBackgroundColor(white);setPadding(dp(20),dp(4),dp(14),dp(4))}
        val heading=label(if(tab=="Mapa")"Mapa" else if(tab=="Listas")"Checklists" else tab,23f,navy,true)
        header.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        if(tab=="Mapa")compactIcon(header,R.drawable.ic_back,"Voltar às metas"){tab="Metas";render()}
        compactIcon(header,R.drawable.ic_more,"Mais opções"){menu()}
        base.addView(header);base.addView(View(this).apply{setBackgroundColor(edge)},LinearLayout.LayoutParams(-1,dp(1)))
        body=column().apply{setPadding(dp(16),dp(12),dp(16),dp(12))}
        if(tab=="Mapa"){
            currentScroll=null;base.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        }else{
            val scroll=ScrollView(this).apply{isFillViewport=true;clipToPadding=false;addView(body)}
            currentScroll=scroll;base.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        }
        nav=line().apply{setBackgroundColor(white);setPadding(dp(5),dp(6),dp(5),dp(8));elevation=dp(4).toFloat()}
        val items=listOf("Metas" to R.drawable.ic_goals,"Tarefas" to R.drawable.ic_tasks,"Agenda" to R.drawable.ic_calendar,"Listas" to R.drawable.ic_lists,"Foco" to R.drawable.ic_focus)
        items.forEach{(s,img)->
            val selected=tab==s||(s=="Metas"&&tab in setOf("Mapa","Resultados"))
            val tint=if(selected)navy else muted
            val cell=column().apply{gravity=Gravity.CENTER;background=ripple(if(selected)pale else white,22);isClickable=true;isFocusable=true;contentDescription=s;isSelected=selected;setOnClickListener{if(tab!=s){tab=s;taskLimit=100;render()}}}
            cell.addView(ImageView(this).apply{setImageResource(img);setColorFilter(tint);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(24),dp(24)))
            cell.addView(label(s,11f,tint,selected).apply{gravity=Gravity.CENTER;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO})
            nav.addView(cell,LinearLayout.LayoutParams(0,dp(56),1f).apply{marginStart=dp(2);marginEnd=dp(2)})
        }
        base.addView(nav);setContentView(base)
        when(tab){"Metas"->metas();"Tarefas"->tasks();"Agenda"->agenda();"Listas"->lists();"Foco"->focus();"Resultados"->results();"Mapa"->map();else->help()}
        if(oldY>0)currentScroll?.let{it.post{it.scrollTo(0,oldY)}}
        if(transition&&android.animation.ValueAnimator.areAnimatorsEnabled()){body.alpha=0.45f;body.translationY=dp(8).toFloat();body.animate().alpha(1f).translationY(0f).setDuration(180).start()}
        if(tab=="Foco"&&rows.any{it.id=="focus-timer"&&!it.done&&(it.time>0||it.snooze>0)})handler.post(tick)
    }
    private fun menu(){
        choices("Mais opções",listOf("Aparência","Resultados","Mapa mental","Permissões de alarmes","Exportar backup","Restaurar backup","Sobre e ajuda","Agente MCP"),listOf(R.drawable.ic_moon,R.drawable.ic_tasks,R.drawable.ic_goals,R.drawable.ic_focus,R.drawable.ic_download,R.drawable.ic_upload,R.drawable.ic_lists,R.drawable.ic_goals)){i->when(i){
            0->appearance();1->{tab="Resultados";render()};2->{tab="Mapa";render()};3->permissions()
            4->startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="application/json";putExtra(Intent.EXTRA_TITLE,"Produtividade-backup.json")},41)
            5->startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="application/json"},42)
            6->{tab="Ajuda";render()};7->choices("Agente MCP",listOf("Conexão remota (internet)","Conexão local (USB)"),listOf(R.drawable.ic_goals,R.drawable.ic_phone)){if(it==0)remoteMcpPanel()else mcpPanel()}
        }}
    }
    private fun remoteMcpPanel(){
        val c=column()
        val current=RemoteMcpService.session?.takeIf{it.active.get()}
        val status=label(current?.status?:"Desligado",16f,navy,true);add(c,status,6)
        add(c,label("Autorize o plugin uma vez. A autorização é renovada automaticamente. O agente funciona enquanto a conexão do celular estiver ativa; as operações solicitadas passam pelo servidor.",13f,muted),12)
        val write=Switch(this).apply{text="Permitir criação e edição";setTextColor(navy);isChecked=current?.allowWrite?:false;minHeight=dp(48)}
        if(current!=null)write.setOnCheckedChangeListener{_,v->current.allowWrite=v}
        add(c,write,10)
        val d=sheet("MCP remoto",content=c)
        fun copy(value:String,secret:Boolean){
            val clip=android.content.ClipData.newPlainText("Produtividade MCP",value)
            if(secret&&Build.VERSION.SDK_INT>=33)clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(clip);say("Copiado.")
        }
        add(c,button("Copiar endereço MCP"){copy(RemoteMcpService.ENDPOINT,false)})
        if(current==null){
            add(c,button("Ativar conexão remota",true){
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),19);say("Autorize as notificações e toque novamente.");return@button}
                try{startForegroundService(Intent(this,RemoteMcpService::class.java).putExtra(RemoteMcpService.WRITE,write.isChecked));d.dismiss();say("Sessão iniciando. Abra MCP remoto para copiar o código.")}catch(_:Exception){say("Não foi possível iniciar a sessão.")}
            })
        }else{
            val pair=button("Copiar código de pareamento",true){if(current.active.get()&&current.ready&&!current.paired&&SystemClock.elapsedRealtime()<current.pairUntil)copy(current.pairingCode,true)else say("Conexão indisponível ou código expirado.")}
            pair.isEnabled=current.ready&&!current.paired;add(c,pair)
            val renew=button("Gerar novo código"){current.renewPair.set(true);say("Aguarde a atualização do código.")};add(c,renew)
            val refresh=object:Runnable{override fun run(){if(!d.isShowing)return;status.text=if(current.active.get())current.status else "Sessão encerrada";pair.isEnabled=current.active.get()&&current.ready&&!current.paired&&SystemClock.elapsedRealtime()<current.pairUntil;renew.visibility=if(current.paired)View.GONE else View.VISIBLE;pair.visibility=if(current.paired)View.GONE else View.VISIBLE;handler.postDelayed(this,800)}}
            d.setOnDismissListener{handler.removeCallbacks(refresh)}
            add(c,button("Pausar conexão"){startService(Intent(this,RemoteMcpService::class.java).setAction(RemoteMcpService.STOP));d.dismiss();say("Conexão pausada. A autorização permanece salva.")})
            add(c,button("Revogar autorização"){AlertDialog.Builder(this).setTitle("Revogar acesso do plugin?").setMessage("O plugin perderá a autorização. Suas tarefas não serão apagadas. A revogação será enviada ao servidor assim que houver conexão.").setNegativeButton("Cancelar",null).setPositiveButton("Revogar"){_,_->current.allowWrite=false;write.isChecked=false;current.revoke.set(true);current.status="Revogando autorização..."}.show()})
            handler.post(refresh)
        }
        add(c,label("O código inicial vale 10 minutos e é de uso único. Pausar mantém a autorização; revogar exige novo pareamento. O agente não pode excluir dados.",12f,muted),0)
        showSheet(d)
    }
    private fun mcpPanel(){
        val c=column()
        val current=mcp?.takeIf{it.active}
        add(c,label(if(current!=null)"Conexão local ativa" else "Conexão local desligada",16f,navy,true),8)
        add(c,label("Conecte uma IA no computador via USB (ADB). O servidor só aceita conexões locais e encerra quando o aplicativo sai do primeiro plano.",13f,muted),12)
        val write=Switch(this).apply{text="Permitir criação e edição";setTextColor(navy);isChecked=current?.allowWrite?:false;minHeight=dp(48)}
        if(current!=null)write.setOnCheckedChangeListener{_,v->current.allowWrite=v}
        add(c,write,10)
        val d=sheet("Agente MCP",content=c)
        if(current==null){
            add(c,button("Ativar sessão",true){
                try{
                    val actions=McpActions(this,store){render()}
                    val connection=LocalMcp{tool,args,allow->actions.call(tool,args,allow)}
                    connection.allowWrite=write.isChecked;mcp=connection
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    d.dismiss();mcpPanel()
                }catch(_:Exception){say("Não foi possível abrir a porta local.")}
            })
        }else{
            add(c,label("Porta: ${LocalMcp.PORT} · chave exclusiva da sessão",13f,muted))
            val keyView=label("",12f,navy).apply{typeface=Typeface.MONOSPACE;setTextIsSelectable(true);visibility=View.GONE}
            add(c,button("Mostrar / ocultar chave"){if(keyView.visibility==View.GONE){keyView.text=current.token;keyView.visibility=View.VISIBLE}else{keyView.text="";keyView.visibility=View.GONE}})
            add(c,keyView,6)
            add(c,button("Copiar chave de acesso"){
                val clipboard=getSystemService(android.content.ClipboardManager::class.java)
                val clip=android.content.ClipData.newPlainText("Chave MCP",current.token)
                if(Build.VERSION.SDK_INT>=33)clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
                clipboard?.setPrimaryClip(clip);say("Chave copiada. Não compartilhe.")
            })
            add(c,button("Encerrar sessão"){current.close();mcp=null;window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);d.dismiss();mcpPanel()})
        }
        add(c,label("O agente não pode excluir itens, restaurar backups ou alterar permissões.",12f,muted),0)
        showSheet(d)
    }
    private fun permissions(){val notifications=Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;val exact=Alerts.exact(this);AlertDialog.Builder(this).setTitle("Permissões dos avisos").setMessage("Notificações: ${if(notifications)"permitidas" else "bloqueadas"}\nAlarmes exatos: ${if(exact)"permitidos" else "bloqueados"}\n\nSem essas permissões, o aviso pode não aparecer ou chegar atrasado. O Android também pode bloquear avisos quando o app é forçado a parar.").setPositiveButton(if(!notifications)"Permitir notificações" else if(!exact)"Permitir alarmes" else "OK"){_,_->if(!notifications&&Build.VERSION.SDK_INT>=33)requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),8)else if(!exact&&Build.VERSION.SDK_INT>=31)startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")))}.setNeutralButton("Configurações"){_,_->startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}.show()}
    private fun progress(parent:LinearLayout,items:List<Item>){
        val total=items.size;val done=items.count{it.done};val percent=if(total==0)0 else done*100/total
        val summary=line();summary.addView(label(if(total==0)"Sem tarefas" else "$done de $total concluídas",12f,muted),LinearLayout.LayoutParams(0,-2,1f));summary.addView(label("$percent%",13f,navy,true));add(parent,summary,6)
        val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=100;progress=percent;progressTintList=ColorStateList.valueOf(gold);progressBackgroundTintList=ColorStateList.valueOf(pale);contentDescription="Progresso: $percent por cento"}
        parent.addView(bar,LinearLayout.LayoutParams(-1,dp(6)).apply{bottomMargin=dp(8)})
    }
    private fun treeTasks(id:String):List<Item>{val out=ArrayList<Item>();val seen=HashSet<String>();val queue=ArrayDeque<String>();queue.add(id);while(queue.isNotEmpty()){val key=queue.removeFirst();if(!seen.add(key))continue;byParent[key].orEmpty().forEach{if(it.kind=="task")out.add(it)else queue.add(it.id)}};return out}
    private fun metas(){
        val roots=rows.filter{it.kind=="goal"};val n=byId[folder]?:return
        val selector=line()
        val pick=button("${byId[root]?.title?:"Escolher árvore"}  ▾"){
            choices("Suas árvores",roots.map{it.title},selected=roots.indexOfFirst{it.id==root}){i->root=roots[i].id;folder=root;mapState=null;render()}
        }.apply{gravity=Gravity.CENTER_VERTICAL or Gravity.START;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;textSize=16f;background=ripple(white,16)}
        selector.addView(pick,LinearLayout.LayoutParams(0,dp(48),1f))
        compactIcon(selector,R.drawable.ic_add,"Nova árvore"){editNode(null,"","goal")}
        compactIcon(selector,R.drawable.ic_goals,"Abrir mapa"){tab="Mapa";render()}
        add(body,selector,12)
        if(folder!=root){val path=line();compactIcon(path,R.drawable.ic_back,"Subir um nível"){folder=n.parent;render()};path.addView(label(n.title,19f,navy,true),LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(8)});add(body,path,6)}
        val c=card();val top=line();top.addView(label("Progresso",14f,navy,true),LinearLayout.LayoutParams(0,-2,1f))
        compactIcon(top,R.drawable.ic_more,"Opções desta meta"){val options=arrayOf("Editar","Resultados","Abrir mapa");choices(n.title,options.toList(),listOf(R.drawable.ic_edit,R.drawable.ic_tasks,R.drawable.ic_goals)){i->when(i){0->editNode(n,n.parent,n.kind);1->{tab="Resultados";render()};2->{tab="Mapa";render()}}}}
        add(c,top,2)
        if(n.notes.isNotBlank()&&n.notes!="Organize seus objetivos pessoais.")add(c,label(n.notes,13f,muted),8)
        progress(c,treeTasks(n.id));add(body,c,12)
        val actions=line();actions.addView(button("+ Tarefa",true){editNode(null,n.id,"task")},LinearLayout.LayoutParams(0,dp(48),1f).apply{marginEnd=dp(8)});actions.addView(button("+ Ramo"){editNode(null,n.id,"project")},LinearLayout.LayoutParams(0,dp(48),1f));add(body,actions,20)
        val children=byParent[n.id].orEmpty();val branches=children.filter{it.kind!="task"};val tasks=children.filter{it.kind=="task"}.sortedWith(compareBy<Item>{it.done}.thenBy{it.due.ifBlank{"9999"}})
        if(branches.isNotEmpty()){section("RAMOS · ${branches.size}");branches.forEach{x->
            val r=card();r.background=ripple(white,18);r.isFocusable=true
            val line=line();line.addView(ImageView(this).apply{setImageResource(R.drawable.ic_goals);setColorFilter(gold);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(24),dp(24)).apply{marginEnd=dp(12)})
            val text=column();add(text,label(x.title,16f,navy,true),0);val ts=treeTasks(x.id);add(text,label("${kindName(x.kind)} · ${ts.count{it.done}}/${ts.size} tarefas",12f,muted),0);line.addView(text,LinearLayout.LayoutParams(0,-2,1f));line.addView(label("›",22f,muted));r.addView(line);r.setOnClickListener{folder=x.id;render()};add(body,r,8)
        }}
        if(tasks.isNotEmpty()){section("TAREFAS · ${tasks.size}");tasks.forEach{taskCard(it)}}
        if(children.isEmpty()){
            val empty=column().apply{gravity=Gravity.CENTER;setPadding(dp(18),dp(24),dp(18),dp(12))}
            empty.addView(ImageView(this).apply{setImageResource(R.drawable.ic_goals);setColorFilter(Color.rgb(159,170,187));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(36),dp(36)))
            add(empty,label("Um espaço para suas ideias",16f,navy,true).apply{gravity=Gravity.CENTER},4)
            add(empty,label("Adicione uma tarefa ou um ramo.",13f,muted).apply{gravity=Gravity.CENTER},0);add(body,empty,0)
        }
    }
    private fun breadcrumb(id:String):String{val parts=ArrayList<String>();val seen=HashSet<String>();var current=byId[id];while(current!=null&&seen.add(current.id)){parts.add(current.title);current=byId[current.parent]};return parts.asReversed().joinToString(" / ")}
    private fun kindName(k:String)=when(k){"goal"->"Meta principal";"area"->"Área";"project"->"Projeto";"task"->"Tarefa";else->k}
    private fun taskCard(x:Item){val c=card();val row=line();val check=CheckBox(this).apply{isChecked=x.done;contentDescription="Concluir ${x.title}";setOnCheckedChangeListener{_,v->val updated=x.copy(done=v,snooze=if(v)0 else x.snooze,lastFire=0);store.save(updated);if(v)Alerts.cancel(this@MainActivity,x.id)else if(updated.time>0)Alerts.schedule(this@MainActivity,updated);render()}};row.addView(check);val text=column();add(text,label(x.title,15f,if(x.done)muted else navy,true).apply{if(x.done)paintFlags=paintFlags or Paint.STRIKE_THRU_TEXT_FLAG},0);val parent=if(tab=="Metas")"" else byId[x.parent]?.title.orEmpty();add(text,label(listOf(parent,x.due.takeIf{it.isNotBlank()}?.let{"Prazo: $it"}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · "),12f),0);row.addView(text,LinearLayout.LayoutParams(0,-2,1f));compactIcon(row,R.drawable.ic_more,"Editar tarefa"){editNode(x,x.parent,"task")};c.addView(row);if(x.notes.isNotBlank())add(c,label(x.notes,13f));if(x.time>0&&!x.done)add(c,label("Aviso: ${format(x.time)}",12f));if(x.snooze>0&&!x.done)add(c,label("Adiado: ${format(x.snooze)}",12f));add(body,c)}
    private fun tasks(){
        add(body,button("+ Nova tarefa",true){
            val options=rows.filter{it.kind in setOf("goal","area","project")}
            if(options.size==1)editNode(null,options[0].id,"task")
            else choices("Em qual ramo?",options.map{breadcrumb(it.id)}){i->editNode(null,options[i].id,"task")}
        })
        val filters=listOf("Pendentes","Hoje","Atrasadas","Concluídas","Todas")
        val tools=line();tools.addView(button("$filter  ▾"){choices("Filtrar tarefas",filters,selected=filters.indexOf(filter)){i->filter=filters[i];taskLimit=100;render()}},LinearLayout.LayoutParams(0,dp(48),1f))
        compactIcon(tools,R.drawable.ic_search,"Buscar tarefas"){
            val c=column();val e=field(c,"Busca",search)
            val d=sheet("Buscar tarefas",content=c,saveLabel="Buscar"){dialog->search=e.text.toString().trim();dialog.dismiss();render()}
            add(c,button("Limpar busca"){search="";d.dismiss();render()});showSheet(d)
        };add(body,tools,12)
        val today=LocalDate.now().toString()
        val tasks=rows.filter{it.kind=="task"&&it.title.contains(search,true)&&when(filter){"Pendentes"->!it.done;"Hoje"->!it.done&&it.due==today;"Atrasadas"->!it.done&&it.due.isNotBlank()&&it.due<today;"Concluídas"->it.done;else->true}}.sortedWith(compareBy<Item>{it.done}.thenBy{it.due.ifBlank{"9999"}})
        section("${tasks.size} ${if(tasks.size==1)"TAREFA" else "TAREFAS"}")
        if(tasks.isEmpty())add(body,label("Nenhuma tarefa neste filtro.",14f,muted))
        tasks.take(taskLimit).forEach{taskCard(it)}
        if(tasks.size>taskLimit)add(body,button("Mostrar mais"){taskLimit+=100;render()})
    }
    private fun field(parent:LinearLayout,hint:String,value:String="",multiline:Boolean=false):EditText{
        add(parent,label(hint,12f,muted,true),4)
        return EditText(this).apply{setText(value);this.hint=when(hint){"Nome"->"Ex.: Estudar matemática";"Observações"->"Opcional";"Título"->"Nome da lista";else->hint};setSingleLine(!multiline);setTextColor(navy);setHintTextColor(muted);textSize=15f;background=shape(page,14,edge);setPadding(dp(14),dp(12),dp(14),dp(12));minHeight=dp(48);if(multiline){minLines=2;maxLines=5;gravity=Gravity.TOP};add(parent,this,12)}
    }
    private fun form():Pair<ScrollView,LinearLayout>{
        val c=column()
        val scroll=object:ScrollView(this){override fun onMeasure(w:Int,h:Int){val max=resources.displayMetrics.heightPixels*55/100;super.onMeasure(w,MeasureSpec.makeMeasureSpec(minOf(max,if(MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED)max else MeasureSpec.getSize(h)),MeasureSpec.AT_MOST))}}
        scroll.isFillViewport=false;scroll.addView(c);return scroll to c
    }
    private fun settingRow(parent:LinearLayout,title:String,value:String,choose:()->Unit,clear:(()->Unit)?=null):TextView{
        val row=line().apply{background=shape(page,14,edge);setPadding(dp(12),dp(5),dp(5),dp(5));minimumHeight=dp(54)}
        val col=column();add(col,label(title,12f,muted),0);val text=label(value,14f,navy,true);add(col,text,0);col.setOnClickListener{choose()};col.isFocusable=true;row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
        compactIcon(row,R.drawable.ic_edit,"Definir $title"){choose()}
        if(clear!=null)compactIcon(row,R.drawable.ic_close,"Remover $title"){clear()}
        add(parent,row,10);return text
    }
    private fun chooseDate(initial:LocalDate=LocalDate.now(),onDate:(LocalDate)->Unit){DatePickerDialog(this,{_,y,m,d->onDate(LocalDate.of(y,m+1,d))},initial.year,initial.monthValue-1,initial.dayOfMonth).show()}
    private fun chooseTime(initial:Long=0,onTime:(Long)->Unit){val dt=if(initial>0)Instant.ofEpochMilli(initial).atZone(ZoneId.systemDefault()) else ZonedDateTime.now().plusMinutes(5);chooseDate(dt.toLocalDate()){d->TimePickerDialog(this,{_,h,m->onTime(d.atTime(h,m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())},dt.hour,dt.minute,true).show()}}
    private fun format(t:Long)=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm"))
    private fun confirmDelete(x:Item){if(x.kind=="goal"&&rows.count{it.kind=="goal"}<=1){say("Mantenha pelo menos uma árvore de metas.");return};AlertDialog.Builder(this).setTitle("Excluir ${x.title}?").setMessage("Os itens dentro dele também serão excluídos.").setNegativeButton("Cancelar",null).setPositiveButton("Excluir"){_,_->val ids=subtree(rows,x.id);ids.forEach{Alerts.cancel(this,it)};store.delete(ids);render()}.show()}
    private fun editNode(old:Item?,parent:String,kind:String){
        val (scroll,c)=form()
        if(old==null&&kind!="goal"){add(c,label("Dentro de: "+breadcrumb(parent),12f,muted),8)}
        val name=field(c,"Nome",old?.title.orEmpty());val notes=field(c,"Observações",old?.notes.orEmpty(),true)
        var type=kind;var parentId=parent;var due=old?.due.orEmpty();var time=old?.time?:0L
        val alarm=Switch(this).apply{text="Som de alarme";setTextColor(navy);isChecked=old?.alarm?:false;minHeight=dp(48)}
        if(kind in setOf("project","area")){
            val types=listOf("area","project");val b=button(kindName(type)){}
            b.setOnClickListener{choices("Tipo de ramo",types.map{kindName(it)},selected=types.indexOf(type)){i->type=types[i];b.text=kindName(type)}};add(c,b)
        }
        if(kind!="goal"&&old!=null){
            val forbidden=subtree(rows,old.id)
            val treeRoot=rows.filter{it.kind=="goal"}.firstOrNull{old.id in subtree(rows,it.id)}?.id?:root
            val allowed=subtree(rows,treeRoot)
            val candidates=rows.filter{it.kind in setOf("goal","area","project")&&it.id !in forbidden&&it.id in allowed}
            val b=button("Ramo pai: ${byId[parentId]?.title.orEmpty()}"){}
            b.setOnClickListener{choices("Mover para outro ramo",candidates.map{breadcrumb(it.id)},selected=candidates.indexOfFirst{it.id==parentId}){i->parentId=candidates[i].id;b.text="Ramo pai: ${candidates[i].title}"}};add(c,b)
        }
        if(kind=="task"){
            lateinit var dv:TextView;lateinit var tv:TextView
            fun updateDue(){dv.text=if(due.isBlank())"Sem prazo" else due}
            fun updateTime(){tv.text=if(time>0)format(time) else "Sem lembrete";alarm.isEnabled=time>0;if(time==0L)alarm.isChecked=false}
            dv=settingRow(c,"Prazo",due.ifBlank{"Sem prazo"},{chooseDate(runCatching{LocalDate.parse(due)}.getOrDefault(LocalDate.now())){due=it.toString();updateDue()}},{due="";updateDue()})
            tv=settingRow(c,"Lembrete",if(time>0)format(time)else "Sem lembrete",{chooseTime(time){time=it;updateTime()}},{time=0;updateTime()})
            add(c,alarm,4);updateTime()
        }
        val remove:(()->Unit)?=if(old!=null&&(kind!="goal"||rows.count{it.kind=="goal"}>1)){{confirmDelete(old)}}else null
        val d=sheet(if(old==null){when{kind=="task"->"Nova tarefa";kind=="goal"->"Nova meta";parent==root->"Novo ramo";else->"Novo sub-ramo"}}else "Editar ${kindName(kind).lowercase()}",content=scroll,saveLabel="Salvar",delete=remove){dialog->
            val t=name.text.toString().trim()
            if(t.isEmpty()||t.length>120||notes.text.length>3000){name.error="Nome de 1 a 120 caracteres; observações até 3000";return@sheet}
            if(time>0&&time<=System.currentTimeMillis()&&time!=old?.time){say("Escolha um horário futuro.");return@sheet}
            val latest=old?.let{store.get(it.id)}
            val x=(latest?:Item(title=t,kind=type)).copy(title=t,kind=type,parent=parentId,notes=notes.text.toString(),due=due,time=time,alarm=alarm.isChecked,snooze=0,lastFire=0,mapX=if(latest!=null&&latest.parent!=parentId)0f else latest?.mapX?:0f,mapY=if(latest!=null&&latest.parent!=parentId)0f else latest?.mapY?:0f)
            store.save(x);Alerts.cancel(this,x.id);Alerts.schedule(this,x);if(type=="goal"){root=x.id;folder=x.id};if(tab=="Mapa"&&old==null){var ancestor:String?=parentId;val visited=HashSet<String>();while(ancestor!=null&&visited.add(ancestor)){collapsedBranches.remove(ancestor);ancestor=byId[ancestor]?.parent?.takeIf{it.isNotEmpty()}};pendingMapFocus=x.id};dialog.dismiss();render()
            if(time>0&&(!Alerts.exact(this)||(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)))permissions()
        };showSheet(d)
    }
    private fun agenda(){add(body,pair("+ Lembrete","+ Alarme",{editReminder(null,false)},{editReminder(null,true)}));val cv=CalendarView(this).apply{date=day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();setOnDateChangeListener{_,y,m,d->day=LocalDate.of(y,m+1,d);render()}};add(body,cv);add(body,label(day.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),20f,navy,true));val reminders=rows.filter{it.kind=="reminder"};val scheduled=rows.filter{it.kind=="task"&&!it.done};val today=(reminders+scheduled).filter{val date=day.toString();it.due==date||(it.time>0&&Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).toLocalDate()==day)||(it.snooze>0&&Instant.ofEpochMilli(it.snooze).atZone(ZoneId.systemDefault()).toLocalDate()==day)}.sortedBy{it.time};if(today.isEmpty())add(body,label("Nenhum aviso para este dia."));today.forEach{if(it.kind=="task")taskCard(it)else reminderCard(it)};add(body,label("Todos os lembretes",20f,navy,true));reminders.filter{it !in today}.sortedBy{if(it.time>0)it.time else Long.MAX_VALUE}.forEach{reminderCard(it)};if(reminders.isEmpty())add(body,label("Crie um lembrete para receber avisos no celular."));add(body,button("Verificar permissões"){permissions()})}
    private fun reminderCard(x:Item){val c=card();add(c,label(if(x.alarm)"ALARME" else "LEMBRETE",12f,gold,true),0);add(c,label(x.title,18f,navy,true),0);add(c,label(if(x.done)"Concluído" else if(x.snooze>0)"Adiado: ${format(x.snooze)}" else if(x.time>0)format(x.time) else "Aviso enviado",14f),2);if(x.repeat!="none")add(c,label("Repete: ${repeatName(x.repeat)}",12f));if(x.notes.isNotBlank())add(c,label(x.notes,13f));add(c,pair("Editar",if(x.done)"Reabrir" else "Concluir",{editReminder(x,x.alarm)},{if(x.done&&(x.time<=System.currentTimeMillis())){editReminder(x,x.alarm);return@pair};val y=x.copy(done=!x.done,snooze=0,lastFire=0);store.save(y);Alerts.cancel(this,y.id);Alerts.schedule(this,y);render()}));if(!x.done)add(c,button("Adiar 10 min"){val y=if(x.lastFire>0||x.repeat!="none")x.copy(snooze=System.currentTimeMillis()+600000,lastFire=0)else x.copy(time=System.currentTimeMillis()+600000);store.save(y);Alerts.cancel(this,y.id);Alerts.schedule(this,y);render()});add(body,c)}
    private fun repeatName(s:String)=when(s){"daily"->"Diariamente";"weekly"->"Semanalmente";"monthly"->"Mensalmente";else->"Não repetir"}
    private fun editReminder(old:Item?,isAlarm:Boolean){
        val (scroll,c)=form();val name=field(c,"Nome",old?.title.orEmpty());val notes=field(c,"Observações",old?.notes.orEmpty(),true)
        var time=old?.time?.takeIf{it>System.currentTimeMillis()}?:maxOf(System.currentTimeMillis()+300000,day.atTime(9,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());var repeat=old?.repeat?:"none"
        lateinit var dateText:TextView;dateText=settingRow(c,"Horário",format(time),{chooseTime(time){time=it;dateText.text=format(it)}})
        val opts=listOf("none","daily","weekly","monthly");lateinit var repeatText:TextView;repeatText=settingRow(c,"Repetição",repeatName(repeat),{choices("Repetição",opts.map{repeatName(it)},selected=opts.indexOf(repeat)){i->repeat=opts[i];repeatText.text=repeatName(repeat)}})
        val alarm=Switch(this).apply{text="Som de alarme";setTextColor(navy);isChecked=isAlarm;minHeight=dp(48)};add(c,alarm)
        val remove:(()->Unit)?=if(old!=null){{confirmDelete(old)}}else null
        val d=sheet("${if(old==null)"Novo" else "Editar"} ${if(isAlarm)"alarme" else "lembrete"}",content=scroll,saveLabel="Salvar",delete=remove){dialog->
            val t=name.text.toString().trim();if(t.isBlank()||t.length>120||notes.text.length>1500){name.error="Confira o nome e as observações";return@sheet};if(time<=System.currentTimeMillis()){say("Escolha um horário futuro.");return@sheet}
            val x=(old?:Item(title=t,kind="reminder")).copy(title=t,notes=notes.text.toString(),time=time,due=Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString(),repeat=repeat,alarm=alarm.isChecked,done=false,snooze=0,lastFire=0,repeatAnchor=if(repeat=="none")0 else if(old!=null&&old.repeat==repeat&&old.time==time&&old.repeatAnchor>0)old.repeatAnchor else time)
            store.save(x);Alerts.cancel(this,x.id);Alerts.schedule(this,x);dialog.dismiss();render();if(!Alerts.exact(this)||(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED))permissions()
        };showSheet(d)
    }
    private fun lists(){add(body,button("+ Nova lista",true){editList(null)});val all=rows.filter{it.kind=="list"};if(all.isEmpty())add(body,label("Nenhuma lista. Crie seu primeiro checklist."));all.forEach{l->val c=card();add(c,label(l.title,21f,navy,true));val items=rows.filter{it.parent==l.id&&it.kind=="check"};progress(c,items);items.forEach{x->add(c,CheckBox(this).apply{text=x.title;isChecked=x.done;setTextColor(navy);minHeight=dp(48);setOnCheckedChangeListener{_,v->store.save(x.copy(done=v));render()}},0)};add(c,pair("Editar","Excluir",{editList(l)},{confirmDelete(l)}));add(body,c)}}
    private fun editList(old:Item?){
        val (scroll,c)=form();val name=field(c,"Título",old?.title.orEmpty());val items=rows.filter{it.parent==old?.id&&it.kind=="check"}
        val contents=field(c,"Um item por linha",items.joinToString("\n"){it.title},true)
        val d=sheet(if(old==null)"Novo checklist" else "Editar checklist","Cada linha vira uma caixa de seleção.",scroll,"Salvar"){dialog->
            val t=name.text.toString().trim();val names=contents.text.toString().lines().map{it.trim()}.filter{it.isNotBlank()}
            if(t.isBlank()||t.length>120||names.size>100||names.any{it.length>180}){name.error="Confira o título e os itens (máximo 100)";return@sheet}
            val list=(old?:Item(title=t,kind="list")).copy(title=t);val unused=items.toMutableList();val updated=names.map{n->unused.firstOrNull{it.title==n}?.also{unused.remove(it)}?:Item(parent=list.id,title=n,kind="check")}
            store.replaceChecklist(list,updated);dialog.dismiss();render()
        };showSheet(d)
    }
    private fun setFocusDuration(minutes:Int){focusMinutes=minutes;prefs.edit().putInt("focusMinutes",minutes).apply();render()}
    private fun customDuration(){
        val c=column();val e=field(c,"Minutos",focusMinutes.toString());e.inputType=android.text.InputType.TYPE_CLASS_NUMBER;e.selectAll()
        val d=sheet("Duração personalizada","Escolha de 1 a 240 minutos.",c,"Aplicar"){dialog->
            val n=e.text.toString().toIntOrNull();if(n==null||n !in 1..240){e.error="Digite um número de 1 a 240";return@sheet}
            dialog.dismiss();setFocusDuration(n)
        };showSheet(d)
    }
    private fun focus(){
        val f=rows.find{it.id=="focus-timer"};val active=f!=null&&!f.done&&(f.time>0||f.snooze>0)
        val c=card();val initial=if(active){val remaining=((maxOf(f!!.time,f.snooze)-System.currentTimeMillis()).coerceAtLeast(0)+999)/1000;String.format(Locale.ROOT,"%02d:%02d",remaining/60,remaining%60)}else "%02d:00".format(focusMinutes)
        clock=label(initial,58f,navy,false).apply{gravity=Gravity.CENTER;setPadding(0,dp(24),0,dp(12));typeface=Typeface.create("sans-serif-light",Typeface.NORMAL);fontFeatureSettings="tnum"};add(c,clock!!)
        add(c,label(if(active)"Em andamento" else "Sessão de foco",14f,muted,true).apply{gravity=Gravity.CENTER},20)
        if(!active){
            add(c,label("Duração · minutos",12f,muted,true),8)
            val presets=listOf(15,25,45,50,60)
            val chips=line()
            presets.forEach{m->val v=button(m.toString(),focusMinutes==m){setFocusDuration(m)}.apply{setPadding(0,0,0,0);minWidth=0;minimumWidth=0};chips.addView(v,LinearLayout.LayoutParams(0,dp(48),1f).apply{marginEnd=dp(4)})}
            add(c,chips,8);add(c,button("Personalizado · $focusMinutes min"){customDuration()},12)
            add(c,button(byId[focusTask]?.title?:"Vincular tarefa (opcional)"){
                val tasks=rows.filter{it.kind=="task"&&!it.done};choices("Tarefa da sessão",listOf("Sem tarefa")+tasks.map{it.title},selected=if(focusTask.isEmpty())0 else tasks.indexOfFirst{it.id==focusTask}+1){i->focusTask=if(i==0)"" else tasks[i-1].id;render()}
            },12)
        }else add(c,label(f?.notes.orEmpty(),14f,muted).apply{gravity=Gravity.CENTER},12)
        add(c,button(if(active)"Encerrar sessão" else "Iniciar foco",true){
            if(active){Alerts.cancel(this,"focus-timer");store.save(f!!.copy(done=true,time=0,snooze=0,lastFire=0))}
            else{val item=Item(id="focus-timer",title="Foco concluído",kind="focus",notes=byId[focusTask]?.title?:"Hora de descansar",time=System.currentTimeMillis()+focusMinutes*60000L,alarm=true);store.save(item);Alerts.schedule(this,item)}
            render();if(!active&&(!Alerts.exact(this)||(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)))permissions()
        },0);add(body,c,10);add(body,label("O aviso depende das permissões de notificação e alarme do Android.",12f,muted))
    }
    private fun results(){title("Cada passo conta.","Acompanhe o progresso das suas metas.");val c=card();add(c,label(rows.find{it.id==root}?.title.orEmpty(),22f,navy,true));progress(c,treeTasks(root));add(body,c);rows.filter{it.parent==root&&it.kind!="task"}.forEach{x->val a=card();add(a,label(x.title,19f,navy,true));progress(a,treeTasks(x.id));add(body,a)};val tasks=treeTasks(root);val overdue=tasks.count{!it.done&&it.due.isNotBlank()&&it.due<LocalDate.now().toString()};add(body,label("$overdue tarefas atrasadas",18f,navy,true))}
    private fun map(){
        val allNodes=layoutTree(rows,root)
        val nodes=visibleTreePositions(allNodes,collapsedBranches)
        val levels=(allNodes.maxOfOrNull{it.depth}?:0)+1
        val toolbar=line();val info=column();add(info,label(byId[root]?.title.orEmpty(),16f,navy,true).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END},0);add(info,label("$levels ${if(levels==1)"nível" else "níveis"} · ${nodes.size}/${allNodes.size} visíveis",12f,muted),0);toolbar.addView(info,LinearLayout.LayoutParams(0,-2,1f))
        compactIcon(toolbar,R.drawable.ic_lists,"Navegar em lista"){val data=allNodes.map{it.item};choices("Navegar pela árvore",data.map{breadcrumb(it.id)}){i->openMapNode(data[i])}}
        add(body,toolbar,8)
        val tree=TreeMapView(this,nodes,mapState,dark,collapsedBranches.toSet(),{mapState=it},{openMapNode(it)},{id,x,y->store.moveMapNode(id,x,y);rows=store.all();byId=rows.associateBy{it.id};byParent=rows.groupBy{it.parent}})
        tree.setMoveMode(mapMoveMode)
        pendingMapFocus?.let{id->tree.post{tree.centerNode(id);pendingMapFocus=null}}
        val mode=line();val hint=label(if(mapMoveMode)"Toque e arraste um nó. Os filhos vão junto." else "Segure um nó para mover · pinça para zoom",12f,muted)
        val toggle=button(if(mapMoveMode)"Concluir" else "Editar layout",mapMoveMode){}
        toggle.setOnClickListener{mapMoveMode=!mapMoveMode;tree.setMoveMode(mapMoveMode);toggle.text=if(mapMoveMode)"Concluir" else "Editar layout";toggle.background=ripple(if(mapMoveMode)primary else pale,22);toggle.setTextColor(if(mapMoveMode)onPrimary else navy);hint.text=if(mapMoveMode)"Toque e arraste um nó. Os filhos vão junto." else "Segure um nó para mover · pinça para zoom"}
        mode.addView(hint,LinearLayout.LayoutParams(0,-2,1f));mode.addView(toggle,LinearLayout.LayoutParams(-2,dp(48)));add(body,mode,6)
        val frame=FrameLayout(this)
        frame.addView(tree,FrameLayout.LayoutParams(-1,-1))
        val tools=line().apply{gravity=Gravity.CENTER;background=shape(white,18,edge);setPadding(dp(3),dp(3),dp(3),dp(3))}
        listOf(Triple(R.drawable.ic_add,"Ampliar",{tree.zoomBy(1.25f)}),Triple(R.drawable.ic_minus,"Reduzir",{tree.zoomBy(0.8f)}),Triple(R.drawable.ic_fit,"Enquadrar árvore",{tree.fit()}),Triple(R.drawable.ic_center,"Centralizar raiz",{tree.centerRoot()})).forEach{(icon,desc,act)->tools.addView(iconButton(icon,desc,false,act),LinearLayout.LayoutParams(dp(48),dp(48)).apply{bottomMargin=dp(3)})}
        
        body.addView(frame,LinearLayout.LayoutParams(-1,0,1f).apply{bottomMargin=dp(8)});add(body,tools,6)
        val bottom=line();if(collapsedBranches.any{it in allNodes.map{n->n.item.id}.toSet()}){compactIcon(bottom,R.drawable.ic_expand,"Expandir todos"){collapsedBranches.removeAll(allNodes.map{it.item.id}.toSet());mapState=null;render()}}
        bottom.addView(button("Auto-organizar"){AlertDialog.Builder(this).setTitle("Restaurar organização automática?").setMessage("As posições personalizadas desta árvore serão redefinidas. Nenhuma tarefa será apagada.").setNegativeButton("Cancelar",null).setPositiveButton("Organizar"){_,_->store.resetMap(subtree(rows,root));mapState=null;render()}.show()},LinearLayout.LayoutParams(0,dp(48),1f))
        compactIcon(bottom,R.drawable.ic_add,"Adicionar ramo ou sub-ramo",true){val parents=allNodes.map{it.item}.filter{it.kind in setOf("goal","area","project")};choices("Em qual ramo criar?",parents.map{breadcrumb(it.id)}){i->editNode(null,parents[i].id,"project")}}
        add(body,bottom,0)
    }
    private fun openMapNode(item:Item){
        val x=store.get(item.id)?:return
        val isBranch=x.kind in setOf("goal","area","project")
        val hasChildren=byParent[x.id].orEmpty().isNotEmpty()
        val addBranch=if(x.kind=="goal")"Criar ramo" else "Criar sub-ramo"
        val collapse=if(x.id in collapsedBranches)"Expandir sub-ramos" else "Recolher sub-ramos"
        val actions=buildList {
            if(isBranch){add(addBranch);add("Adicionar tarefa");if(hasChildren)add(collapse);add("Abrir ramo");add("Editar")}else add("Editar tarefa")
            if(x.kind!="goal")add("Alterar ramo pai")
            add("Mover no mapa");if(x.kind!="goal")add("Excluir")
        }
        val icons=actions.map{when(it){addBranch,"Adicionar tarefa"->R.drawable.ic_add;collapse->R.drawable.ic_expand;"Mover no mapa"->R.drawable.ic_move;"Excluir"->R.drawable.ic_close;"Alterar ramo pai","Abrir ramo"->R.drawable.ic_goals;else->R.drawable.ic_edit}}
        choices(x.title,actions,icons){i->when(actions[i]){
            addBranch->editNode(null,x.id,"project")
            collapse->{if(!collapsedBranches.add(x.id))collapsedBranches.remove(x.id);pendingMapFocus=x.id;render()}
            "Editar tarefa","Editar"->editNode(x,x.parent,x.kind)
            "Abrir ramo"->{folder=x.id;tab="Metas";render()}
            "Adicionar tarefa"->editNode(null,x.id,"task")
            "Alterar ramo pai"->reparent(x)
            "Mover no mapa"->{mapMoveMode=true;var ancestor=byId[x.parent];val seen=HashSet<String>();while(ancestor!=null&&seen.add(ancestor.id)){collapsedBranches.remove(ancestor.id);ancestor=byId[ancestor.parent]};pendingMapFocus=x.id;render()}
            "Excluir"->confirmDelete(x)
        }}
    }
    private fun reparent(x:Item){
        val blocked=subtree(rows,x.id);val allowed=subtree(rows,root)
        val candidates=rows.filter{it.id in allowed&&it.id !in blocked&&it.kind in setOf("goal","area","project")}
        choices("Mover para outro ramo",candidates.map{breadcrumb(it.id)},selected=candidates.indexOfFirst{it.id==x.parent}){i->
            val parent=candidates[i].id
            if(parent!=x.parent){store.get(x.id)?.let{store.save(it.copy(parent=parent,mapX=0f,mapY=0f))};mapState=null;render()}
        }
    }
    private fun help(){title("Sobre e ajuda","Produtividade · Android");add(body,label("Metas: crie árvores, áreas e projetos.\n\nTarefas: acompanhe prazos e pendências.\n\nAgenda: programe lembretes com som.\n\nListas: marque cada passo.\n\nFoco: inicie uma sessão com aviso final.\n\nResultados e mapa mental ficam no menu superior.\n\nOs dados ficam neste aparelho. Exporte um backup regularmente.\n\nOs avisos dependem das permissões do sistema e não funcionam após forçar a parada do app até que ele seja reaberto."));add(body,button("Permissões"){permissions()})}
    @Deprecated("Legacy document picker") override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data);if(resultCode!=RESULT_OK)return;val uri=data?.data?:return;if(requestCode==41){runCatching{contentResolver.openOutputStream(uri)?.use{it.write(store.export().toByteArray(Charsets.UTF_8))}?:error("Arquivo indisponível")}.onSuccess{say("Backup exportado")}.onFailure{say("Não foi possível exportar")}}else if(requestCode==42){AlertDialog.Builder(this).setTitle("Restaurar backup?").setMessage("Isso substituirá todos os dados locais. Exporte um backup antes.").setNegativeButton("Cancelar",null).setPositiveButton("Restaurar"){_,_->runCatching{val raw=contentResolver.openInputStream(uri)?.use{val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);while(true){val count=it.read(buffer);if(count<0)break;require(out.size()+count<=8_000_000);out.write(buffer,0,count)};out.toString("UTF-8")}?:error("Arquivo indisponível");val old=store.all();store.restore(raw);old.forEach{Alerts.cancel(this,it.id)};Alerts.restore(this)}.onSuccess{say("Backup restaurado");render()}.onFailure{say("Backup inválido ou indisponível")}}.show()}}
    @Deprecated("Legacy back") override fun onBackPressed(){if(tab=="Metas"&&folder!=root){folder=rows.find{it.id==folder}?.parent?:root;render()}else if(tab!="Metas"){tab="Metas";render()}else super.onBackPressed()}
}
