/*
 * HartVault native password-first presentation layer.
 * Based on KeePassDX (GPL-3.0-or-later); database actions remain upstream.
 */
package com.kunzisoft.keepass.view

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.*
import android.text.method.PasswordTransformationMethod
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.database.element.EntryId
import com.kunzisoft.keepass.hartvault.AuditItem
import com.kunzisoft.keepass.hartvault.AuditReport
import com.kunzisoft.keepass.model.EntryInfo
import com.kunzisoft.keepass.model.SortedNodeInfo
import com.kunzisoft.keepass.timeout.timeoutCopyToClipboard
import java.security.SecureRandom
import java.util.Locale
import kotlin.math.roundToInt

class HartVaultPremiumView(
    private val activity: Activity,
    private val panel: FrameLayout,
    private val nav: LinearLayout,
    private val onTab: (String) -> Unit,
    private val onSearch: () -> Unit,
    private val onAdd: () -> Unit,
    private val onLock: () -> Unit,
    private val onOpen: (SortedNodeInfo) -> Unit,
    private val onSettings: () -> Unit,
    private val onAbout: () -> Unit,
    private val onImport: () -> Unit,
    private val onAudit: (Boolean) -> Unit,
    private val onOpenAuditEntry: (EntryId) -> Unit,
    private val onBackup: () -> Unit
) {
    data class PasswordRow(val id:EntryId,val title:String,val username:String,val host:String,val favorite:Boolean)
    data class Draft(val title:String,val website:String,val username:String,val password:CharArray,val notes:String,val favorite:Boolean)
    data class ImportRow(val title:String,val host:String)
    data class ImportPreview(val count:Int,val skipped:Int,val digest:String,val examples:List<ImportRow>)
    data class Choice(val title:String,val subtitle:String,val action:()->Unit)
    private val pref=activity.getSharedPreferences("hartvault_simple_layout",Context.MODE_PRIVATE)
    private var dark=pref.getBoolean("dark",false)
    private fun color(light:String,night:String)=Color.parseColor(if(dark)night else light)
    private val bg get()=color("#F0F3FB","#101827")
    private val card get()=color("#FFFFFF","#1C283B")
    private val field get()=color("#E7ECF7","#24334A")
    private val ink get()=color("#111827","#F2F5FC")
    private val muted get()=color("#566176","#ADBED3")
    private val border get()=color("#DCE3F0","#34445A")
    private val blue get()=color("#075DE4","#83B9FF")
    private val blueLight get()=color("#DCE9FF","#203B5C")
    private val green get()=color("#138342","#75D9AD")
    private val amber get()=color("#A65D00","#FFD08A")
    private val red get()=color("#BA2333","#FFA4AD")
    private var dialog:Dialog?=null
    private var query=""
    private var rows:List<PasswordRow>?=null
    private var current="Passwords"
    private var lastReport:AuditReport?=null
    private var lastStatus=""
    private var lastCanAdd=false
    private var lastFailed=false
    private val tabs=linkedMapOf("Passwords" to R.drawable.hv_lock,"Security" to R.drawable.hv_security,"Settings" to R.drawable.hv_settings)
    private val tabViews=mutableMapOf<String,Triple<LinearLayout,ImageView,TextView>>()
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density).roundToInt()
    private fun shape(c:Int,r:Int=16,s:Int?=null)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat();if(s!=null)setStroke(dp(1),s)}
    private fun gradient()=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.parseColor("#2680F7"),Color.parseColor("#0755D9"))).apply{cornerRadius=dp(28).toFloat()}
    private fun col()=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun label(value:String,size:Int=16,c:Int=ink,bold:Boolean=false)=TextView(activity).apply{
        text=value;textSize=size.toFloat();setTextColor(c)
        if(bold)typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    private fun icon(res:Int,c:Int=blue,size:Int=24)=ImageView(activity).apply{setImageResource(res);setColorFilter(c);layoutParams=LinearLayout.LayoutParams(dp(size),dp(size));importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO}
    private fun gap(p:LinearLayout,h:Int=12){p.addView(View(activity),LinearLayout.LayoutParams(1,dp(h)))}
    private fun divider(p:LinearLayout){p.addView(View(activity).apply{setBackgroundColor(border)},LinearLayout.LayoutParams(-1,dp(1)))}
    private fun action(v:View,title:String,fn:()->Unit){v.isClickable=true;v.isFocusable=true;v.filterTouchesWhenObscured=true;v.contentDescription=title;v.setOnClickListener{fn()}}
    private fun button(title:String,res:Int?,primary:Boolean,fn:()->Unit)=row().apply{
        background=if(primary)gradient() else shape(blueLight,26);minimumHeight=dp(52);gravity=Gravity.CENTER
        setPadding(dp(12),dp(8),dp(12),dp(8))
        if(res!=null)addView(icon(res,if(primary)Color.WHITE else blue,22))
        addView(label(title,16,if(primary)Color.WHITE else blue,true).apply{if(res!=null)setPadding(dp(9),0,0,0)})
        action(this,title,fn)
    }
    private fun card(p:LinearLayout,pad:Int=14)=col().apply{
        background=shape(card,20,border);setPadding(dp(pad),dp(pad),dp(pad),dp(pad))
        if(Build.VERSION.SDK_INT>=21)elevation=dp(1).toFloat()
        p.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
    private fun logo(title:String,host:String,size:Int=44):FrameLayout{
        val res=when{
            match(host,"netflix.com")->R.drawable.hv_brand_netflix
            match(host,"google.com")||match(host,"gmail.com")->R.drawable.hv_brand_google
            match(host,"amazon.com")||match(host,"amazon.co.uk")||match(host,"amazon.de")->R.drawable.hv_brand_amazon
            match(host,"paypal.com")->R.drawable.hv_brand_paypal
            match(host,"microsoft.com")||match(host,"live.com")||match(host,"outlook.com")->R.drawable.hv_brand_microsoft
            match(host,"spotify.com")->R.drawable.hv_brand_spotify
            match(host,"airbnb.com")||match(host,"airbnb.co.uk")->R.drawable.hv_brand_airbnb
            else->0
        }
        return FrameLayout(activity).apply{
            background=shape(if(res!=0)Color.WHITE else blueLight,12,border);layoutParams=LinearLayout.LayoutParams(dp(size),dp(size))
            if(res!=0)addView(ImageView(activity).apply{setImageResource(res);scaleType=ImageView.ScaleType.FIT_CENTER},FrameLayout.LayoutParams(dp(size*2/3),dp(size*2/3),Gravity.CENTER))
            else addView(label(title.trim().take(1).uppercase(Locale.ROOT).ifBlank{"?"},20,blue,true).apply{gravity=Gravity.CENTER},FrameLayout.LayoutParams(-1,-1))
        }
    }
    private fun header(p:LinearLayout,title:String,back:(()->Unit)?=null){
        val bar=row()
        if(back!=null){val b=label("‹",30,blue,true).apply{gravity=Gravity.CENTER;background=shape(blueLight,22)}
            bar.addView(b,LinearLayout.LayoutParams(dp(44),dp(44)).apply{marginEnd=dp(10)});action(b,"Back",back)}
        val mark=ImageView(activity).apply{setImageResource(R.drawable.hartvault_logo);background=shape(Color.parseColor("#0964E9"),12);if(Build.VERSION.SDK_INT>=21)clipToOutline=true}
        bar.addView(mark,LinearLayout.LayoutParams(dp(42),dp(42)))
        bar.addView(label("HartVault",21,ink,true).apply{setPadding(dp(10),0,0,0)},LinearLayout.LayoutParams(0,-2,1f))
        if(back==null){val b=FrameLayout(activity).apply{background=shape(blueLight,24)}
            b.addView(icon(R.drawable.hv_lock),FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));bar.addView(b,LinearLayout.LayoutParams(dp(48),dp(48)));action(b,"Lock HartVault",onLock)}
        p.addView(bar);gap(p,16);p.addView(label(title,32,ink,true));gap(p,14)
    }
    init{buildNav();selectTab("Passwords")}
    private fun buildNav(){
        nav.removeAllViews();tabViews.clear();nav.setBackgroundColor(card);nav.setPadding(dp(8),dp(6),dp(8),dp(6))
        tabs.forEach{(name,res)->
            val v=col().apply{gravity=Gravity.CENTER;minimumHeight=dp(62);setPadding(dp(4),dp(5),dp(4),dp(5))}
            val image=icon(res,muted,24);val caption=label(name,13,muted,true).apply{gravity=Gravity.CENTER}
            v.addView(image);gap(v,3);v.addView(caption);nav.addView(v,LinearLayout.LayoutParams(0,-2,1f))
            tabViews[name]=Triple(v,image,caption);action(v,name){onTab(name)}
        }
    }
    fun selectTab(selected:String){tabViews.forEach{(name,parts)->
        val active=name==selected;parts.first.isSelected=active;parts.first.background=shape(if(active)blueLight else card,18)
        parts.second.setColorFilter(if(active)blue else muted);parts.third.setTextColor(if(active)blue else muted)
    }}
    fun clearContent(){panel.removeAllViews();rows=null;lastReport=null;lastStatus="";query=""}
    fun dismissAndClear(){dialog?.dismiss();dialog=null;clearContent()}
    private fun base()=col().apply{setBackgroundColor(bg);setPadding(dp(18),dp(14),dp(18),dp(12));filterTouchesWhenObscured=true}
    private fun scroll(body:LinearLayout)=ScrollView(activity).apply{isFillViewport=true;isVerticalScrollBarEnabled=false;addView(body,FrameLayout.LayoutParams(-1,-2))}
    private fun simpleRow(p:LinearLayout,title:String,sub:String,res:Int,fn:()->Unit){
        val r=row().apply{minimumHeight=dp(66);setPadding(0,dp(8),0,dp(8))}
        val tile=FrameLayout(activity).apply{background=shape(blueLight,13)}
        tile.addView(icon(res),FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));r.addView(tile,LinearLayout.LayoutParams(dp(44),dp(44)))
        val info=col().apply{setPadding(dp(12),0,dp(8),0)};info.addView(label(title,16,ink,true));if(sub.isNotBlank())info.addView(label(sub,13,muted))
        r.addView(info,LinearLayout.LayoutParams(0,-2,1f));r.addView(icon(R.drawable.hv_chevron,muted,18));p.addView(r);action(r,title,fn)
    }
    private fun passwordRow(e:PasswordRow)=row().apply{
        minimumHeight=dp(66);setPadding(dp(10),dp(8),dp(10),dp(8));setBackgroundColor(card)
        addView(logo(e.title,e.host))
        val info=col().apply{setPadding(dp(12),0,dp(8),0)}
        info.addView(label(e.title,17,ink,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END})
        info.addView(label(e.username.ifBlank{e.host.ifBlank{"Saved password"}},13,muted).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END})
        addView(info,LinearLayout.LayoutParams(0,-2,1f));if(e.favorite)addView(icon(R.drawable.hv_star,Color.parseColor("#D98C04"),18))
        addView(icon(R.drawable.hv_chevron,muted,18));action(this,e.title){onOpenAuditEntry(e.id)}
    }
    fun render(tab:String,nodes:List<SortedNodeInfo>,canAdd:Boolean,scope:String,report:AuditReport?=null,auditStatus:String="",passwords:List<PasswordRow>?=null,failed:Boolean=false){
        current=tab;rows=passwords;lastReport=report;lastStatus=auditStatus;lastCanAdd=canAdd;lastFailed=failed
        panel.removeAllViews();panel.setBackgroundColor(bg);val body=base();header(body,tab)
        if(tab=="Passwords"){renderPasswords(body,passwords,canAdd,failed);panel.addView(body,FrameLayout.LayoutParams(-1,-1))}
        else{if(tab=="Security")renderSecurity(body,report,auditStatus) else renderSettings(body);panel.addView(scroll(body),FrameLayout.LayoutParams(-1,-1))}
        selectTab(tab)
    }
    private fun renderPasswords(body:LinearLayout,all:List<PasswordRow>?,canAdd:Boolean,failed:Boolean){
        val search=EditText(activity).apply{
            background=shape(field,22);setTextColor(ink);setHintTextColor(muted);hint="Search passwords";textSize=16f
            isSingleLine=true;setPadding(dp(16),0,dp(14),0);setText(query);isSaveEnabled=false
            val d=androidx.core.content.ContextCompat.getDrawable(activity,R.drawable.hv_search)?.mutate()
            d?.let{androidx.core.graphics.drawable.DrawableCompat.setTint(it,muted);it.setBounds(0,0,dp(22),dp(22))}
            setCompoundDrawables(d,null,null,null);compoundDrawablePadding=dp(10)
            if(Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        body.addView(search,LinearLayout.LayoutParams(-1,dp(52)));gap(body,14)
        val favourites=all.orEmpty().filter{it.favorite}
        if(favourites.isNotEmpty()){
            val h=row();h.addView(icon(R.drawable.hv_star,Color.parseColor("#D98C04")));h.addView(label("Favourites",18,ink,true).apply{setPadding(dp(9),0,0,0)});body.addView(h);gap(body,8)
            val strip=HorizontalScrollView(activity).apply{isHorizontalScrollBarEnabled=false};val tiles=row()
            favourites.take(30).forEach{e->val tile=col().apply{gravity=Gravity.CENTER;background=shape(card,16,border);setPadding(dp(7),dp(9),dp(7),dp(9))}
                tile.addView(logo(e.title,e.host,38));gap(tile,5);tile.addView(label(e.title,13,ink,true).apply{maxLines=1;ellipsize=TextUtils.TruncateAt.END})
                tiles.addView(tile,LinearLayout.LayoutParams(dp(88),dp(86)).apply{marginEnd=dp(8)});action(tile,e.title){onOpenAuditEntry(e.id)}}
            strip.addView(tiles);body.addView(strip,LinearLayout.LayoutParams(-1,-2));gap(body,14)
        }
        val frame=FrameLayout(activity).apply{background=shape(card,20,border);if(Build.VERSION.SDK_INT>=21)clipToOutline=true}
        val list=RecyclerView(activity).apply{layoutManager=LinearLayoutManager(activity);isVerticalScrollBarEnabled=false}
        val empty=label("",16,muted).apply{gravity=Gravity.CENTER;setPadding(dp(20),dp(20),dp(20),dp(20))}
        frame.addView(list,FrameLayout.LayoutParams(-1,-1));frame.addView(empty,FrameLayout.LayoutParams(-1,-1));body.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        class Holder(val root:LinearLayout):RecyclerView.ViewHolder(root)
        var visible=listOf<PasswordRow>()
        val adapter=object:RecyclerView.Adapter<Holder>(){
            override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Holder(col().apply{layoutParams=RecyclerView.LayoutParams(-1,-2)})
            override fun getItemCount()=visible.size
            override fun onBindViewHolder(holder:Holder,position:Int){holder.root.removeAllViews();holder.root.addView(passwordRow(visible[position]));if(position<visible.lastIndex)divider(holder.root)}
        }
        list.adapter=adapter
        fun filter(){
            visible=all.orEmpty().filter{query.isBlank()||it.title.contains(query,true)||it.username.contains(query,true)||it.host.contains(query,true)}
            adapter.notifyDataSetChanged();empty.visibility=if(visible.isEmpty())View.VISIBLE else View.GONE
            empty.text=when{failed->"Could not load passwords. Lock and reopen HartVault.";all==null->"Loading your passwords…";all.isEmpty()->"No passwords yet.\nAdd your first password or import from Chrome.";else->"No matching passwords."}
        }
        search.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){query=s?.toString().orEmpty();filter()}
            override fun afterTextChanged(s:Editable?){}
        })
        filter();gap(body,12)
        if(canAdd){if(all?.isEmpty()==true){body.addView(button("Import passwords",R.drawable.hv_vault,false,onImport));gap(body,8)};body.addView(button("Add password",R.drawable.hv_add,true,onAdd))}
        body.isFocusableInTouchMode=true;body.requestFocus()
    }
    private inner class Gauge(private val score:Int?):View(activity){
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas);val side=minOf(width,height).toFloat();val cx=width/2f;val cy=height/2f;val r=side*.39f
            paint.style=Paint.Style.STROKE;paint.strokeWidth=side*.085f;paint.strokeCap=Paint.Cap.ROUND;paint.color=field;canvas.drawCircle(cx,cy,r,paint)
            paint.color=blue;if(score!=null)canvas.drawArc(RectF(cx-r,cy-r,cx+r,cy+r),-90f,360f*score.coerceIn(0,1000)/1000f,false,paint)
            paint.style=Paint.Style.FILL;paint.textAlign=Paint.Align.CENTER;paint.typeface=Typeface.DEFAULT_BOLD;paint.color=ink;paint.textSize=side*.25f;canvas.drawText(score?.toString()?:"—",cx,cy+side*.035f,paint)
            paint.color=muted;paint.textSize=side*.1f;paint.typeface=Typeface.DEFAULT;canvas.drawText("/ 1000",cx,cy+side*.17f,paint)
        }
    }
    private fun renderSecurity(body:LinearLayout,report:AuditReport?,status:String){
        val hero=card(body);val r=row();val score=report?.score;r.addView(Gauge(score),LinearLayout.LayoutParams(dp(136),dp(136)))
        val info=col().apply{setPadding(dp(12),0,0,0)}
        val rating=when{score==null->"Not checked";score>=850->"Very good";score>=650->"Good";score>=400->"Needs attention";else->"At risk"}
        info.addView(label(rating,18,if(score!=null&&score>=850)green else ink,true));info.addView(label(if(score==null)"Check passwords to see your score." else "Estimated password health.",13,muted));r.addView(info,LinearLayout.LayoutParams(0,-2,1f));hero.addView(r);gap(body,14)
        fun problem(title:String,sub:String,items:List<AuditItem>?,tint:Int){
            val box=card(body);val line=row();line.addView(icon(R.drawable.hv_security,tint,28))
            val text=col().apply{setPadding(dp(12),0,dp(6),0)};text.addView(label(title,16,ink,true));text.addView(label(sub,13,muted));line.addView(text,LinearLayout.LayoutParams(0,-2,1f));line.addView(label(items?.size?.toString()?:"—",16,tint,true));line.addView(icon(R.drawable.hv_chevron,muted,18));box.addView(line)
            action(box,title){if(items==null)Toast.makeText(activity,"Run a security check first.",Toast.LENGTH_SHORT).show() else showIssues(title,items)};gap(body,10)
        }
        problem("Weak passwords","Passwords that are easy to guess.",report?.items?.filter{it.weak},amber)
        problem("Reused passwords","Same password on multiple accounts.",report?.items?.filter{it.reused},amber)
        problem("Found in breaches","Passwords found in known data leaks.",if(report?.online==true&&report.checkedOnline>0)report.items.filter{it.exposed==true}else null,red)
        if(status.isNotBlank()){body.addView(label(status,13,muted));gap(body,8)}
        if(report?.online==true){body.addView(label(report.checkedOnline.toString()+" checked online · "+report.notCheckedOnline+" not checked",13,muted));gap(body,8)}
        if(report?.complete==false){body.addView(label("Some entries could not be checked.",13,amber));gap(body,8)}
        body.addView(button("Run security check",R.drawable.hv_security,true){onAudit(false)});gap(body,8)
        body.addView(button("Check breaches online",R.drawable.hv_security,false){showChoices("Check breaches online","A small part of a password hash and connection information are sent to Have I Been Pwned, never the password.",listOf(Choice("Check now","Optional online check"){onAudit(true)}))})
        gap(body,8);body.addView(label("A good score does not guarantee account safety.",12,muted))
    }
    private fun showIssues(title:String,items:List<AuditItem>){
        val d=newDialog();val body=base();header(body,title){d.dismiss()}
        if(items.isEmpty())body.addView(label("No matching passwords found.",16,muted))
        else{val box=card(body);items.take(100).forEachIndexed{i,e->val item=rows?.firstOrNull{it.id==e.id}
            if(item!=null)box.addView(passwordRow(item).apply{action(this,e.title){d.dismiss();onOpenAuditEntry(e.id)}})
            else simpleRow(box,e.title,e.summary(),R.drawable.hv_key){d.dismiss();onOpenAuditEntry(e.id)}
            if(i<minOf(items.size,100)-1)divider(box)}
            if(items.size>100)body.addView(label("Showing the first 100 matches.",13,muted))}
        showDialog(d,scroll(body))
    }
    private fun renderSettings(body:LinearLayout){
        val box=card(body)
        simpleRow(box,"Autofill","Choose HartVault in Android settings",R.drawable.hv_key){
            try{if(Build.VERSION.SDK_INT>=26)activity.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,Uri.parse("package:"+activity.packageName))) else Toast.makeText(activity,"Autofill needs Android 8 or newer.",Toast.LENGTH_LONG).show()}catch(_:Exception){onSettings()}
        };divider(box)
        simpleRow(box,"Fingerprint unlock","Manage fingerprint unlocking",R.drawable.hv_lock,onSettings);divider(box)
        simpleRow(box,"Auto-lock","Choose when HartVault locks",R.drawable.hv_clock,onSettings);divider(box)
        simpleRow(box,"Appearance",if(dark)"Dark" else "Light",R.drawable.hv_sliders){dark=!dark;pref.edit().putBoolean("dark",dark).apply();buildNav();render(current,emptyList(),lastCanAdd,"",lastReport,lastStatus,rows,lastFailed)};divider(box)
        simpleRow(box,"Import passwords","Import your Chrome export",R.drawable.hv_vault,onImport);divider(box)
        simpleRow(box,"Backup","Save an encrypted backup",R.drawable.hv_folder,onBackup);divider(box)
        simpleRow(box,"Advanced settings","Optional account and vault tools",R.drawable.hv_settings,onSettings)
        gap(body,20);body.addView(button("Lock HartVault",R.drawable.hv_lock,true,onLock));gap(body);body.addView(button("About HartVault",null,false,onAbout))
    }
    private fun newDialog():Dialog{dialog?.dismiss();val d=Dialog(activity,android.R.style.Theme_Material_Light_NoActionBar);dialog=d;d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.setOnDismissListener{if(dialog===d)dialog=null};return d}
    private fun showDialog(d:Dialog,content:View){d.setContentView(content);d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();d.window?.setLayout(-1,-1);d.window?.setBackgroundDrawableResource(android.R.color.transparent);d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)}
    private fun input(p:LinearLayout,name:String,initial:String,hintText:String,kind:Int=InputType.TYPE_CLASS_TEXT,multi:Boolean=false):EditText{
        p.addView(label(name,15,ink,true));gap(p,5)
        val e=EditText(activity).apply{setTextColor(ink);setHintTextColor(muted);textSize=16f;background=shape(field,12,border);setPadding(dp(13),dp(10),dp(13),dp(10));inputType=kind;if(!multi)setSingleLine(true)else minLines=3;hint=hintText;setText(initial);minimumHeight=dp(49);isSaveEnabled=false;filterTouchesWhenObscured=true;if(Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO}
        p.addView(e,LinearLayout.LayoutParams(-1,-2));gap(p,12);return e
    }
    fun showPasswordEditor(existing:EntryInfo?,readOnly:Boolean,onAdvanced:()->Unit,onSave:(Draft)->Unit){
        val d=newDialog();val body=base();header(body,if(existing==null)"Add password" else "Password"){d.dismiss()}
        val box=card(body);val r=row();val title=existing?.title?.ifBlank{"Saved password"}?:"New password"
        r.addView(logo(title,hostOf(existing?.url.orEmpty()),52));r.addView(label(title,20,ink,true).apply{setPadding(dp(12),0,0,0)},LinearLayout.LayoutParams(0,-2,1f));box.addView(r);gap(body,16)
        val name=input(body,"Account name",existing?.title.orEmpty(),"Netflix")
        val website=input(body,"Website",existing?.url.orEmpty(),"netflix.com",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val username=input(body,"Email or username",existing?.username.orEmpty(),"Your email or username")
        val password=input(body,"Password",existing?.password?.concatToString().orEmpty(),"Enter password",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        password.transformationMethod=PasswordTransformationMethod.getInstance()
        val tools=row();tools.addView(button("Show",null,false){password.transformationMethod=if(password.transformationMethod==null)PasswordTransformationMethod.getInstance()else null;password.setSelection(password.text.length)},LinearLayout.LayoutParams(0,-2,1f))
        tools.addView(button("Copy",null,false){activity.timeoutCopyToClipboard("Password",password.text.toString(),true)},LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(6)})
        if(!readOnly)tools.addView(button("Generate",null,false){val chars="ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%&*+-_";val random=SecureRandom();password.setText(CharArray(24){chars[random.nextInt(chars.length)]}.concatToString());password.transformationMethod=PasswordTransformationMethod.getInstance()},LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(6)})
        body.addView(tools);gap(body,14)
        val notes=input(body,"Notes (optional)",existing?.notes.orEmpty(),"Anything else to remember",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,true)
        val favorite=Switch(activity).apply{text="Add to favourites";setTextColor(ink);textSize=16f;minimumHeight=dp(52);isChecked=existing?.tags?.toStringList()?.any{isFavourite(it)}==true;isSaveEnabled=false}
        body.addView(favorite);gap(body)
        if(readOnly){listOf(name,website,username,password,notes).forEach{it.isEnabled=false};favorite.isEnabled=false}
        else body.addView(button("Save password",null,true){
            val titleText=name.text.toString().trim();val urlText=website.text.toString().trim()
            if(titleText.isBlank()&&urlText.isBlank()){name.error="Enter an account name";return@button}
            if(password.text.isEmpty()){password.error="Enter a password";return@button}
            val normalized=if(urlText.isNotBlank()&&!urlText.contains("://"))"https://"+urlText else urlText
            val secret=CharArray(password.text.length){password.text[it]}
            val draft=Draft(titleText.ifBlank{hostOf(normalized).ifBlank{"Saved password"}},normalized,username.text.toString(),secret,notes.text.toString(),favorite.isChecked)
            try{onSave(draft);d.dismiss()}finally{secret.fill('\u0000')}
        })
        if(existing!=null){gap(body,8);body.addView(button("More account options",null,false){d.dismiss();onAdvanced()})}
        body.isFocusableInTouchMode=true;body.requestFocus()
        d.setOnDismissListener{listOf(name,website,username,password,notes).forEach{it.text?.clear()};if(dialog===d)dialog=null}
        showDialog(d,scroll(body))
    }
    fun showImportPreview(preview:ImportPreview,confirm:()->Unit){
        val d=newDialog();val body=base();header(body,"Import passwords"){d.dismiss()}
        body.addView(label("From Chrome",18,muted));gap(body)
        val file=card(body);file.addView(label("1  Password export selected",17,ink,true));gap(file,8);file.addView(label(preview.count.toString()+" passwords found",15,muted));gap(body)
        val items=card(body);items.addView(label("2  Preview passwords",17,ink,true))
        preview.examples.forEach{item->val r=row().apply{minimumHeight=dp(56)};r.addView(logo(item.title,item.host,40));r.addView(label(item.title,16,ink,true).apply{setPadding(dp(10),0,0,0)},LinearLayout.LayoutParams(0,-2,1f));items.addView(r)};gap(body)
        val end=card(body);end.addView(label("3  Import to HartVault",17,ink,true));gap(end,6);end.addView(label("Exact duplicates are skipped. Existing passwords are not overwritten.",14,muted))
        if(preview.skipped>0)end.addView(label(preview.skipped.toString()+" incomplete rows will be skipped.",14,amber))
        gap(body);body.addView(label("Your export is not encrypted. Delete it after checking the import.",13,muted));gap(body)
        body.addView(button("Import "+preview.count+" passwords",null,true){d.dismiss();confirm()});showDialog(d,scroll(body))
    }
    fun showChoices(title:String,subtitle:String,choices:List<Choice>){val d=newDialog();val body=base();header(body,title){d.dismiss()};body.addView(label(subtitle,15,muted));gap(body);val box=card(body);choices.forEach{choice->simpleRow(box,choice.title,choice.subtitle,R.drawable.hv_chevron){d.dismiss();choice.action()}};showDialog(d,scroll(body))}
    companion object{
        fun hostOf(url:String):String=try{val value=url.trim();val uri=java.net.URI(if(value.contains("://"))value else "https://"+value);if(uri.scheme.equals("https",true)||uri.scheme.equals("http",true))uri.host?.lowercase(Locale.ROOT)?.trimEnd('.').orEmpty()else ""}catch(_:Exception){""}
        fun isFavourite(tag:String)=tag.lowercase(Locale.ROOT) in setOf("favorite","favourite","favorites","favourites")
        private fun match(host:String,domain:String)=host==domain||host.endsWith("."+domain)
    }
}
