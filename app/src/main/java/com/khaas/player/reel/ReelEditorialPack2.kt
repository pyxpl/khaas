package com.khaas.player.reel

import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Second expansion pack: 16 deliberately different editorial, print, broadcast and kinetic-motion templates.
 * Templates are stateless and use the existing composition/cache/render pipeline.
 */

class FrontPageTemplate : ReelTemplate("FRONTPAGE", "Front Page", "A full newspaper cover with a living headline", 0xFFB92825.toInt(), 0xFFF0E9D8.toInt()) {
    override val bgColor = 0xFFF0E9D8.toInt()
    private val ink = 0xFF1D1B19.toInt(); private val red = 0xFFB92825.toInt()
    override fun compose(b: Beat, e: Env): Comp {
        val main = ReelLayout.fit(ReelLayout.paint(Faces.serifBlack, if (b.complex) 0f else -.025f), TU.toks(b, true), e.box(.07f,.31f,.93f,.58f), if (b.kind == Beat.Kind.WORD) e.m*.20f else e.m*.105f, Al.L,.5f,1.08f)
        val sub = TU.small(ReelLayout.paint(Faces.serifItalic), b.before.lastOrNull(), e.box(.08f,.78f,.92f,.88f), e.m*.045f, Al.L)
        return Comp(arrayOf(main,sub), floatArrayOf(b.variant.toFloat()), b.seed, arrayOf("THE KHAAS CHRONICLE", "VOL. ${TU.pad2(b.index+1)}"))
    }
    override fun background(f: Frame) {
        val fx=f.fx; val c=f.c; val dp=f.dp; val l=f.w*.065f; val r=f.w*.935f
        fx.fill(c,bgColor); fx.grain(c,f.w,f.h,.08f,f.frameNo/5)
        TU.label(f,"THE KHAAS CHRONICLE",f.w*.5f,f.h*.13f,dp*25f,ink,1f,Faces.serifBlack,-.035f,Paint.Align.CENTER)
        fx.line(c,l,f.h*.16f,r,f.h*.16f,dp*2f,ink,1f); fx.line(c,l,f.h*.175f,r,f.h*.175f,dp*.7f,ink,.8f)
        fx.rect(c,l,f.h*.195f,l+f.w*.22f,f.h*.23f,red,1f)
        TU.label(f,"MUSIC / CULTURE",l+f.w*.012f,f.h*.218f,dp*9f,0xFFFFFFFF.toInt(),1f,Faces.mono,.04f)
        TU.label(f,f.timeText,r,f.h*.218f,dp*10f,ink,.85f,Faces.mono,.04f,Paint.Align.RIGHT)
        fx.photo(c,f.art,l,f.h*.63f,r,f.h*.755f,.88f); fx.halftone(c,f.w,f.h,.08f,dp)
        fx.line(c,l,f.h*.765f,r,f.h*.765f,dp,ink,.7f)
        TU.label(f,f.artistUp,l,f.h*.93f,dp*9f,ink,.75f,Faces.mono,.08f)
        TU.label(f,"SPECIAL EDITION",r,f.h*.93f,dp*9f,red,.9f,Faces.mono,.08f,Paint.Align.RIGHT)
    }
    override fun foreground(f: Frame) {
        val fx=f.fx; val c=f.c; val b=f.comp.b(0); val a=1f-Ease.inCubic(f.out); val l=f.w*.07f
        TU.label(f,"EXCLUSIVE LYRIC / ${f.comp.s(1)}",l,f.h*.285f,f.dp*9f,red,a,Faces.mono,.08f)
        fx.text(Faces.serifBlack,if (f.beat.complex) 0f else -.025f,ink,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outExpo(f.stag(i,b.words.size,75f,480f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)red else ink,p*a);fx.wordXf(c,w,1f+.025f*(1f-p),1f+.025f*(1f-p),0f,0f,(1f-p)*w.size*.22f)}}
        val sub=f.comp.b(1); if(!sub.isEmpty){fx.text(Faces.serifItalic,0f,ink,.72f*a*Ease.seg(f.t,500f,850f));fx.block(c,sub)}
        val p=Ease.outCubic(f.seg(0f,800f));fx.rect(c,l,f.h*.605f,l+f.w*.86f*p,f.h*.611f,red,a)
    }
}

class TabloidTemplate : ReelTemplate("TABLOID", "Tabloid", "Punchy cover lines, tilted type and loud print energy", 0xFFFFE500.toInt(), 0xFFD71920.toInt()) {
    override val bgColor=0xFFD71920.toInt(); private val yellow=0xFFFFE500.toInt(); private val white=0xFFFFFFFF.toInt()
    override fun compose(b:Beat,e:Env):Comp {
        val main=ReelLayout.fit(ReelLayout.paint(Faces.condensed,if (b.complex) 0f else -.035f),TU.toks(b,true),e.box(.055f,.3f,.945f,.68f),if(b.kind==Beat.Kind.WORD)e.m*.25f else e.m*.14f,Al.C,.5f,1.12f)
        val small=TU.small(ReelLayout.paint(Faces.black),b.nextText,e.box(.09f,.79f,.91f,.87f),e.m*.04f,Al.C,true)
        return Comp(arrayOf(main,small),FloatArray(0),b.seed,arrayOf("EXTRA / EXTRA",TU.counter(b)))
    }
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.halftone(c,f.w,f.h,.1f,dp)
        fx.rect(c,0f,f.h*.09f,f.w,f.h*.22f,yellow,1f);TU.label(f,"EXTRA! EXTRA!",f.w*.5f,f.h*.185f,dp*25f,bgColor,1f,Faces.black,-.03f,Paint.Align.CENTER)
        c.save();c.rotate(-5f,f.w*.5f,f.h*.78f);fx.rect(c,-f.w*.1f,f.h*.72f,f.w*1.1f,f.h*.91f,0xFF171717.toInt(),.96f);c.restore()
        TU.label(f,"KHAAS • THE SOUND EDITION",f.w*.5f,f.h*.965f,dp*9f,white,.9f,Faces.mono,.08f,Paint.Align.CENTER)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val pulse=1f+.018f*sin(f.clock*7f)
        TU.label(f,f.comp.s(0),f.w*.5f,f.h*.275f,f.dp*10f,yellow,a,Faces.mono,.1f,Paint.Align.CENTER)
        fx.text(Faces.condensed,if (f.beat.complex) 0f else -.035f,white,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outBack(f.stag(i,b.words.size,48f,330f));if(p>.003f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)yellow else white,p*a);fx.wordXf(c,w,pulse*(.94f+.06f*p),pulse*(.94f+.06f*p),if (i % 2 == 0) -1.2f else 1.2f,(1f-p)*w.size*.1f,0f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.black,0f,yellow,.9f*a);fx.block(c,n)}
    }
}

class TypewriterTemplate : ReelTemplate("TYPEWRITER", "Typewriter", "A line typed into existence, one character at a time", 0xFFD9C9A7.toInt(), 0xFF171713.toInt()) {
    override val bgColor=0xFF171713.toInt(); private val paper=0xFFE9DCC0.toInt(); private val green=0xFFB6C98A.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.mono,if (b.complex) 0f else .015f),b.tokens,e.box(.09f,.32f,.91f,.67f),if(b.kind==Beat.Kind.WORD)e.m*.18f else e.m*.085f,Al.L,.5f,1.25f,balanced=false)
        return Comp(arrayOf(main),floatArrayOf(b.seed.toFloat()),b.seed,arrayOf("KHAAS / TYPE 01",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.vignette(c,f.w,f.h,.52f)
        fx.rect(c,f.w*.065f,f.h*.13f,f.w*.935f,f.h*.87f,0xFF24241D.toInt(),.65f);fx.line(c,f.w*.1f,f.h*.22f,f.w*.9f,f.h*.22f,dp,green,.32f)
        for(i in 0..11){val y=f.h*(.25f+i*.047f);fx.line(c,f.w*.1f,y,f.w*.9f,y,dp*.55f,paper,.07f)}
        TU.label(f,"KHAAS / MANUSCRIPT",f.w*.1f,f.h*.18f,dp*10f,green,.9f,Faces.mono,.08f)
        TU.label(f,"REC  ●",f.w*.9f,f.h*.18f,dp*9f,0xFFE26C55.toInt(),.8f,Faces.mono,.05f,Paint.Align.RIGHT)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);var offset=0
        val spacing=if (f.beat.complex) 0f else .015f
        var cursorX=0f;var cursorY=0f;var cursorSize=0f;var revealed=false
        fx.text(Faces.mono,spacing,paper,a)
        for(w in b.words){
            val local=Ease.clamp01((f.t*f.speed-offset*20f)/max(100f,w.n*20f))
            val count=(w.n*local).toInt().coerceIn(0,w.n)
            for(k in 0 until count)fx.cluster(c,w,k)
            if(count>0){cursorX=w.x+w.cuts[count];cursorY=w.y;cursorSize=w.size;revealed=true}
            offset+=w.n
        }
        val cursor=Ease.seg(f.t,180f,700f);if(cursor>0f && revealed){val x=cursorX+f.dp*3f;val y=cursorY;fx.rect(c,x,y-cursorSize*.78f,x+f.dp*2.5f,y+f.dp*3f,green,a*(.35f+.65f*abs(sin(f.clock*5f))))}
        TU.label(f,f.comp.s(0),f.w*.1f,f.h*.79f,f.dp*9f,green,.55f*a,Faces.mono,.08f)
    }
}

class MarqueeTemplate : ReelTemplate("MARQUEE", "Marquee", "A moving cinema-sign headline with chasing bulbs", 0xFFFFC247.toInt(), 0xFF171019.toInt()) {
    override val bgColor=0xFF171019.toInt(); private val gold=0xFFFFC247.toInt(); private val cream=0xFFFFF3D5.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.02f),TU.toks(b,true),e.box(.07f,.34f,.93f,.65f),if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.11f,Al.C,.5f,1.1f)
        val nxt=TU.small(ReelLayout.paint(Faces.mono),b.nextText,e.box(.12f,.75f,.88f,.83f),e.m*.035f,Al.C,true);return Comp(arrayOf(main,nxt),FloatArray(0),b.seed,arrayOf("TONIGHT / LIVE"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.ring(c,f.w*.5f,f.h*.5f,f.w*.62f,dp*1.2f,gold,.14f)
        fx.rrect(c,f.w*.045f,f.h*.19f,f.w*.955f,f.h*.85f,dp*12f,0xFF30202B.toInt(),.85f);fx.rrect(c,f.w*.06f,f.h*.205f,f.w*.94f,f.h*.835f,dp*8f,gold,.13f)
        for(row in 0..1)for(i in 0..18){val x=f.w*(.09f+i*.045f);val y=f.h*(.235f+row*.56f);val pulse=.38f+.62f*(.5f+.5f*sin(f.clock*3f+i*.8f+row));fx.dot(c,x,y,dp*1.8f,gold,pulse)}
        TU.label(f,"K H A A S   P I C T U R E S",f.w*.5f,f.h*.285f,dp*9f,cream,.8f,Faces.mono,.06f,Paint.Align.CENTER)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val pulse=.96f+.04f*sin(f.clock*2f)
        fx.text(Faces.black,if (f.beat.complex) 0f else -.02f,cream,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,85f,500f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)gold else cream,a*p);fx.wordXf(c,w,pulse,pulse,0f,0f,(1f-p)*w.size*.35f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.mono,0f,gold,.65f*a);fx.block(c,n)}
    }
}

class CutoutTemplate : ReelTemplate("CUTOUT", "Cutout", "Layered paper shapes and tactile cut-and-paste typography", 0xFFE85D3F.toInt(), 0xFFF1E7D6.toInt()) {
    override val bgColor=0xFFF1E7D6.toInt();private val ink=0xFF1C1B1A.toInt();private val coral=0xFFE85D3F.toInt();private val blue=0xFF526E8D.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.035f),TU.toks(b,true),e.box(.1f,.3f,.9f,.68f),if(b.kind==Beat.Kind.WORD)e.m*.22f else e.m*.12f,Al.L,.5f,1.1f)
        return Comp(arrayOf(main),floatArrayOf((b.variant%3).toFloat()),b.seed,arrayOf("CUT / PASTE",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.rect(c,f.w*.04f,f.h*.18f,f.w*.96f,f.h*.84f,0xFFE3D7C3.toInt(),.55f)
        c.save();c.rotate(-9f,f.w*.77f,f.h*.26f);fx.rect(c,f.w*.59f,f.h*.17f,f.w*.94f,f.h*.34f,coral,.95f);c.restore()
        c.save();c.rotate(7f,f.w*.22f,f.h*.77f);fx.rect(c,f.w*.06f,f.h*.69f,f.w*.45f,f.h*.87f,blue,.95f);c.restore()
        fx.line(c,f.w*.08f,f.h*.22f,f.w*.9f,f.h*.22f,dp,ink,.26f);TU.label(f,"KHAAS / COLLAGE DEPT.",f.w*.09f,f.h*.145f,dp*10f,ink,.9f,Faces.mono,.09f)
        fx.ring(c,f.w*.83f,f.h*.72f,f.w*.09f,dp*5f,coral,.55f);fx.dot(c,f.w*.83f,f.h*.72f,dp*5f,ink,.8f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inCubic(f.out)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outBack(f.stag(i,b.words.size,72f,420f));if(p>.003f){val col=if(i%3==0)coral else if(i%3==1)ink else blue
            fx.text(Faces.black,if (f.beat.complex) 0f else -0.035f,0xFF000000.toInt(),.2f*a*p);fx.wordXf(c,w,1f,1f,if(i%2==0)-1.5f else 1.5f,(1f-p)*w.size*.12f,(1f-p)*w.size*.15f)
            fx.text(Faces.black,if (f.beat.complex) 0f else -0.035f,col,a*p);fx.wordXf(c,w,1f,1f,if(i%2==0)-1.5f else 1.5f,0f,0f)}}
        TU.label(f,f.comp.s(0),f.w*.1f,f.h*.765f,f.dp*9f,ink,.7f*a,Faces.mono,.1f)
    }
}

class BlueprintTemplate : ReelTemplate("BLUEPRINT", "Blueprint", "Technical drafting grid with measured circular motion", 0xFF75C7E8.toInt(), 0xFF08243B.toInt()) {
    override val bgColor=0xFF08243B.toInt();private val cyan=0xFF75C7E8.toInt();private val pale=0xFFE6F5F8.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.light,if (b.complex) 0f else .005f),b.tokens,e.box(.1f,.34f,.9f,.64f),if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.105f,Al.C,.5f,1.14f)
        val nxt=TU.small(ReelLayout.paint(Faces.mono),b.nextText,e.box(.12f,.75f,.88f,.83f),e.m*.034f,Al.C);return Comp(arrayOf(main,nxt),FloatArray(0),b.seed,arrayOf("PLATE ${TU.pad2(b.index+1)}"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);val step=f.w/12f
        for(i in 0..12){val x=i*step;fx.line(c,x,0f,x,f.h,dp*.55f,cyan,.12f)}
        for(i in 0..18){val y=i*f.h/18f;fx.line(c,0f,y,f.w,y,dp*.55f,cyan,.1f)}
        val cx=f.w*.5f;val cy=f.h*.49f;val r=min(f.w,f.h)*.31f;fx.ring(c,cx,cy,r,dp,cyan,.35f);fx.ring(c,cx,cy,r*.72f,dp*.65f,cyan,.2f);fx.dashRing(c,cx,cy,r*1.12f,dp,dp*2f,dp*8f,f.clock*8f,cyan,.5f)
        fx.line(c,cx-r*1.3f,cy,cx+r*1.3f,cy,dp,cyan,.26f);fx.line(c,cx,cy-r*1.3f,cx,cy+r*1.3f,dp,cyan,.26f)
        TU.label(f,"KHAAS / DRAWING 07",f.w*.08f,f.h*.13f,dp*10f,cyan,.9f,Faces.mono,.06f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val pulse=1f+.014f*sin(f.clock*2.5f)
        fx.text(Faces.light,if (f.beat.complex) 0f else .005f,pale,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,65f,450f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)cyan else pale,a*p);fx.wordXf(c,w,pulse,pulse,0f,0f,(1f-p)*w.size*.2f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.mono,0f,cyan,.7f*a);fx.block(c,n)}
        fx.dot(c,f.w*.88f,f.h*.83f,f.dp*3f,cyan,a)
    }
}

class RisoTemplate : ReelTemplate("RISO", "Riso Print", "Two-colour risograph layers with ink drift and halftone texture", 0xFFFF5D48.toInt(), 0xFF275D83.toInt()) {
    override val bgColor=0xFFF2E7D1.toInt();private val vermilion=0xFFE64B39.toInt();private val blue=0xFF285C82.toInt();private val paper=0xFFF2E7D1.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.025f),TU.toks(b,true),e.box(.08f,.31f,.92f,.67f),if(b.kind==Beat.Kind.WORD)e.m*.23f else e.m*.12f,Al.C,.5f,1.08f)
        val sub=TU.small(ReelLayout.paint(Faces.serifItalic),b.before.lastOrNull(),e.box(.12f,.76f,.88f,.85f),e.m*.04f,Al.C);return Comp(arrayOf(main,sub),FloatArray(0),b.seed,arrayOf("RISO / EDITION 02"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,paper);fx.grain(c,f.w,f.h,.17f,f.frameNo/3);fx.halftone(c,f.w,f.h,.09f,dp)
        fx.rect(c,f.w*.07f,f.h*.105f,f.w*.93f,f.h*.18f,blue,.96f);TU.label(f,"KHAAS PRINT WORKS",f.w*.5f,f.h*.158f,dp*13f,paper,1f,Faces.black,.025f,Paint.Align.CENTER)
        fx.ring(c,f.w*.17f,f.h*.78f,f.w*.09f,dp*4f,vermilion,.5f);fx.ring(c,f.w*.83f,f.h*.23f,f.w*.075f,dp*5f,blue,.5f)
        fx.line(c,f.w*.08f,f.h*.91f,f.w*.92f,f.h*.91f,dp,blue,.45f);TU.label(f,f.artistUp,f.w*.08f,f.h*.95f,dp*9f,blue,.8f,Faces.mono,.08f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val dx=f.dp*(1.5f+sin(f.clock*1.8f)*.8f)
        fx.text(Faces.black,if (f.beat.complex) 0f else -0.025f,blue,.72f*a);for(w in b.words)fx.word(c,w,dx,dx*.35f)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,75f,430f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)vermilion else 0xFF211F1B.toInt(),a*p);fx.wordXf(c,w,1f,1f,0f,0f,(1f-p)*w.size*.2f)}}
        val sub=f.comp.b(1);if(!sub.isEmpty){fx.text(Faces.serifItalic,0f,blue,.7f*a);fx.block(c,sub)}
    }
}

class VhsTemplate : ReelTemplate("VHS", "VHS Broadcast", "Analog broadcast noise, tracking bars and chromatic echoes", 0xFF63F5D0.toInt(), 0xFF101521.toInt()) {
    override val bgColor=0xFF101521.toInt();private val mint=0xFF63F5D0.toInt();private val pink=0xFFFF638E.toInt();private val white=0xFFEAF2F7.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.02f),TU.toks(b,true),e.box(.07f,.34f,.93f,.66f),if(b.kind==Beat.Kind.WORD)e.m*.22f else e.m*.11f,Al.C,.5f,1.12f)
        return Comp(arrayOf(main),FloatArray(0),b.seed,arrayOf("PLAY  ▷  KHAAS",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.vGradient(c,f.w,f.h,0xFF20223A.toInt(),bgColor);fx.scanlines(c,f.w,f.h,.32f,dp,f.clock*12f);fx.vignette(c,f.w,f.h,.55f)
        val y=f.h*(.21f+Rng.f(f.beat.seed,f.frameNo%13)*.52f);fx.rect(c,0f,y,f.w,y+f.h*.012f,white,.14f);fx.rect(c,0f,y+f.h*.012f,f.w,y+f.h*.018f,mint,.14f)
        TU.label(f,"▶  KHAAS VHS",f.w*.07f,f.h*.12f,dp*10f,mint,.9f,Faces.mono,.04f);TU.label(f,"SP   00: "+f.timeText,f.w*.93f,f.h*.12f,dp*9f,white,.8f,Faces.mono,.04f,Paint.Align.RIGHT)
        fx.rect(c,f.w*.07f,f.h*.87f,f.w*.93f,f.h*.872f,pink,.6f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val hit=Ease.hit(f.t,260f)
        if(hit>.2f){fx.echo(c,2,f.dp*2.2f,0f,.22f){q->fx.text(Faces.black,if (f.beat.complex) 0f else -0.02f,pink,a*q);fx.block(c,b)}}
        val glitch=if(hit>.18f)1f else 0f
        fx.text(Faces.black,if (f.beat.complex) 0f else -0.02f,white,a)
        fx.slices(c,f.w,b.top,b.bottom,if(glitch>0f)5 else 0,f.w*.025f,f.beat.seed){fx.block(c,b)}
        if(glitch>0f)fx.noiseBlocks(c,f.w,f.h,8,f.beat.seed,f.frameNo,mint,.24f, f.w*.18f,f.h*.025f)
        val bar=Ease.seg(f.t,250f,750f);fx.rect(c,f.w*.07f,f.h*.73f,f.w*(.07f+.86f*bar),f.h*.735f,mint,a)
    }
}

class ContactSheetTemplate : ReelTemplate("CONTACTSHEET", "Contact Sheet", "A moving grid of lyric frames like a director's contact sheet", 0xFFECDBB8.toInt(), 0xFF202020.toInt()) {
    override val bgColor=0xFF202020.toInt();private val paper=0xFFECDBB8.toInt();private val orange=0xFFFF694D.toInt();private val ink=0xFF171717.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black),TU.toks(b,true),e.box(.12f,.34f,.88f,.65f),if(b.kind==Beat.Kind.WORD)e.m*.19f else e.m*.1f,Al.C,.5f,1.1f)
        val prev=TU.small(ReelLayout.paint(Faces.mono),b.before.lastOrNull(),e.box(.07f,.76f,.48f,.83f),e.m*.026f,Al.L,true);val next=TU.small(ReelLayout.paint(Faces.mono),b.nextText,e.box(.52f,.76f,.93f,.83f),e.m*.026f,Al.R,true)
        return Comp(arrayOf(main,prev,next),FloatArray(0),b.seed,arrayOf("FRAME ${TU.pad2(b.index+1)}"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);val l=f.w*.06f;val top=f.h*.16f;val gap=dp*5f;val cw=(f.w*.88f-gap*2)/3f;val ch=f.h*.17f
        for(row in 0..2)for(col in 0..2){val x=l+col*(cw+gap);val y=top+row*(ch+gap);val a=.25f+.12f*((row+col)%3);fx.rect(c,x,y,x+cw,y+ch,if((row+col)%3==0)orange else paper,a);fx.rect(c,x+dp*3f,y+dp*3f,x+cw-dp*3f,y+ch-dp*3f,ink,.55f);fx.dot(c,x+cw*.5f,y+ch*.5f,dp*(2f+((row+col)%2)),paper,.7f)}
        fx.rect(c,l,f.h*.105f,l+f.w*.22f,f.h*.135f,orange,1f);TU.label(f,"KHAAS / CONTACT SHEET",l+f.w*.24f,f.h*.13f,dp*9f,paper,.9f,Faces.mono,.04f)
        TU.label(f,f.timeText,f.w*.94f,f.h*.95f,dp*9f,paper,.65f,Faces.mono,.03f,Paint.Align.RIGHT)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val p=Ease.outCubic(f.seg(0f,700f));val cx=f.w*.5f;val cy=f.h*.49f;val w=f.w*.84f;val h=f.h*.32f
        fx.rect(c,cx-w*.5f-p*f.dp*2f,cy-h*.5f-p*f.dp*2f,cx+w*.5f+p*f.dp*2f,cy+h*.5f+p*f.dp*2f,orange,a);fx.rect(c,cx-w*.5f,cy-h*.5f,cx+w*.5f,cy+h*.5f,paper,a)
        fx.text(Faces.black,0f,ink,a)
        for(i in b.words.indices){val word=b.words[i];val q=Ease.outExpo(f.stag(i,b.words.size,70f,430f));if(q>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)orange else ink,a*q);fx.wordXf(c,word,1f,1f,0f,0f,(1f-q)*word.size*.22f)}}
        val p1=f.comp.b(1);val p2=f.comp.b(2);fx.text(Faces.mono,0f,paper,.65f*a);fx.block(c,p1);fx.block(c,p2)
    }
}

class CinemaScopeTemplate : ReelTemplate("CINEMASCOPE", "Cinemascope", "Letterboxed film typography and a slow dramatic reveal", 0xFFE5CDA0.toInt(), 0xFF08090D.toInt()) {
    override val bgColor=0xFF08090D.toInt();private val gold=0xFFE5CDA0.toInt();private val white=0xFFF7F3EC.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.serifItalic,if (b.complex) 0f else .015f),b.tokens,e.box(.08f,.38f,.92f,.63f),if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.105f,Al.C,.5f,1.2f)
        val sub=TU.small(ReelLayout.paint(Faces.light),b.nextText,e.box(.18f,.7f,.82f,.78f),e.m*.032f,Al.C);return Comp(arrayOf(main,sub),FloatArray(0),b.seed,arrayOf("A KHAAS FILM",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,0xFF08090D.toInt());fx.vGradient(c,f.w,f.h,0xFF1A1A20.toInt(),0xFF050507.toInt());fx.rect(c,0f,0f,f.w,f.h*.19f,0xFF000000.toInt(),1f);fx.rect(c,0f,f.h*.81f,f.w,f.h,0xFF000000.toInt(),1f)
        fx.rays(c,f.w*.5f,f.h*.5f,f.w*.44f,f.clock*2f,gold,.07f);fx.glow(c,f.w*.5f,f.h*.5f,f.w*.42f,gold,.08f)
        TU.label(f,"K H A A S   P R E S E N T S",f.w*.5f,f.h*.135f,dp*8f,gold,.85f,Faces.mono,.04f,Paint.Align.CENTER)
        TU.label(f,f.titleUp,f.w*.5f,f.h*.88f,dp*9f,white,.6f,Faces.serif,.12f,Paint.Align.CENTER)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val zoom=1f+.012f*sin(f.clock*.8f)
        fx.text(Faces.serifItalic,if (f.beat.complex) 0f else .015f,white,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,105f,700f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)gold else white,a*p);fx.wordXf(c,w,zoom,zoom,0f,0f,(1f-p)*w.size*.15f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.light,0f,gold,.6f*a*Ease.seg(f.t,650f,1200f));fx.block(c,n)}
        val line=Ease.outCubic(f.seg(0f,1250f));fx.line(c,f.w*.24f,f.h*.68f,f.w*(.24f+.52f*line),f.h*.68f,f.dp, gold,.65f*a)
    }
}

class StencilTemplate : ReelTemplate("STENCIL", "Stencil", "Industrial cutout lettering with warning-stripe motion", 0xFFFFD84A.toInt(), 0xFF171717.toInt()) {
    override val bgColor=0xFF171717.toInt();private val yellow=0xFFFFD84A.toInt();private val paper=0xFFF4F0E5.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.condensed,if (b.complex) 0f else -.045f),TU.toks(b,true),e.box(.07f,.31f,.93f,.68f),if(b.kind==Beat.Kind.WORD)e.m*.25f else e.m*.13f,Al.L,.5f,1.08f)
        return Comp(arrayOf(main),FloatArray(0),b.seed,arrayOf("KHAAS / INDUSTRIAL TYPE",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);for(i in -3..18){val x=i*f.w*.08f; c.save();c.rotate(-18f,x,f.h*.12f);fx.rect(c,x,f.h*.09f,x+f.w*.025f,f.h*.91f,yellow,.055f);c.restore()}
        fx.rect(c,0f,f.h*.12f,f.w,f.h*.2f,yellow,1f);TU.label(f,"HANDLE WITH FEELING",f.w*.07f,f.h*.17f,dp*13f,bgColor,1f,Faces.black,.04f)
        fx.line(c,f.w*.07f,f.h*.88f,f.w*.93f,f.h*.88f,dp*2f,paper,.3f);TU.label(f,f.artistUp,f.w*.07f,f.h*.93f,dp*9f,paper,.65f,Faces.mono,.08f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out)
        fx.text(Faces.condensed,if (f.beat.complex) 0f else -.045f,paper,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outBack(f.stag(i,b.words.size,50f,340f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)yellow else paper,a*p);fx.wordXf(c,w,1f,1f,0f,(1f-p)*w.size*.34f,0f)}}
        val q=Ease.seg(f.t,180f,720f);fx.rect(c,f.w*.07f,f.h*.72f,f.w*(.07f+.86f*q),f.h*.727f,yellow,.85f*a)
        if(q>.15f)fx.noiseBlocks(c,f.w,f.h,5,f.beat.seed,f.frameNo,yellow,.12f*a,f.w*.1f,f.h*.015f)
    }
}

class MagazineTemplate : ReelTemplate("MAGAZINE", "Cover Story", "A music magazine cover with layered coverlines and portrait framing", 0xFFEF5B42.toInt(), 0xFFEEE6D9.toInt()) {
    override val bgColor=0xFFEEE6D9.toInt();private val ink=0xFF1A1A1A.toInt();private val red=0xFFEF5B42.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.025f),TU.toks(b,true),e.box(.08f,.39f,.92f,.65f),if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.105f,Al.L,.5f,1.1f)
        val quote=TU.small(ReelLayout.paint(Faces.serifItalic),b.nextText,e.box(.1f,.73f,.9f,.82f),e.m*.039f,Al.L);return Comp(arrayOf(main,quote),FloatArray(0),b.seed,arrayOf("THE SOUND ISSUE",TU.counter(b)))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;val l=f.w*.06f;val r=f.w*.94f;fx.fill(c,bgColor)
        fx.photo(c,f.art,l,f.h*.2f,r,f.h*.69f,.76f);fx.rect(c,l,f.h*.2f,r,f.h*.69f,0xFF111111.toInt(),.17f);fx.halftone(c,f.w,f.h,.06f,dp)
        TU.label(f,"KHAAS",l,f.h*.16f,dp*36f,red,1f,Faces.black,-.06f);TU.label(f,"THE SOUND ISSUE",r,f.h*.15f,dp*9f,ink,.9f,Faces.mono,.08f,Paint.Align.RIGHT)
        fx.rect(c,l,f.h*.875f,l+f.w*.29f,f.h*.91f,red,1f);TU.label(f,"COVER STORY",l+f.w*.015f,f.h*.899f,dp*9f,0xFFFFFFFF.toInt(),1f,Faces.mono,.04f)
        TU.label(f,f.artistUp,r,f.h*.92f,dp*9f,ink,.8f,Faces.mono,.06f,Paint.Align.RIGHT)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out)
        fx.rect(c,f.w*.07f,f.h*.345f,f.w*.93f,f.h*.69f,bgColor,.28f*a)
        fx.text(Faces.black,if (f.beat.complex) 0f else -.025f,ink,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,70f,440f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)red else ink,a*p);fx.wordXf(c,w,1f,1f,0f,(1f-p)*w.size*.12f,0f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.serifItalic,0f,ink,.85f*a);fx.block(c,n)}
        val pulse=.5f+.5f*sin(f.clock*2f);fx.ring(c,f.w*.88f,f.h*.27f,f.dp*(12f+3f*pulse),f.dp*2f,red,.9f)
    }
}

class SignalTemplate : ReelTemplate("SIGNAL", "Signal", "A kinetic audio-signal composition that breathes with the song", 0xFFB6FF4A.toInt(), 0xFF10150F.toInt()) {
    override val bgColor=0xFF10150F.toInt();private val lime=0xFFB6FF4A.toInt();private val white=0xFFF2F6E8.toInt();override val usesLevel=true
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.02f),TU.toks(b,true),e.box(.09f,.36f,.91f,.63f),if(b.kind==Beat.Kind.WORD)e.m*.21f else e.m*.11f,Al.C,.5f,1.1f)
        return Comp(arrayOf(main),FloatArray(0),b.seed,arrayOf("SIGNAL / ${TU.pad2(b.index+1)}"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.vGradient(c,f.w,f.h,0xFF182219.toInt(),bgColor);val cx=f.w*.5f;val cy=f.h*.49f
        val levels=f.wave?:f.scratch;if(f.wave==null){for(i in levels.indices)levels[i]=.12f+.2f*f.levelAt((i-48)*38f)}
        fx.radialBars(c,cx,cy,min(f.w,f.h)*.21f,min(f.w,f.h)*.15f,levels,f.clock*13f,dp*2.1f,lime,.58f)
        fx.ring(c,cx,cy,min(f.w,f.h)*.2f,dp,white,.16f);fx.dashRing(c,cx,cy,min(f.w,f.h)*.38f,dp,dp*2f,dp*8f,-f.clock*11f,lime,.42f)
        TU.label(f,"KHAAS / SIGNAL FLOW",f.w*.08f,f.h*.13f,dp*10f,lime,.9f,Faces.mono,.06f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val level=f.levelAt(0f);val scale=1f+level*.035f
        fx.text(Faces.black,if (f.beat.complex) 0f else -.02f,white,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,70f,430f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)lime else white,a*p);fx.wordXf(c,w,scale,scale,0f,0f,(1f-p)*w.size*.18f)}}
        val pulse=Ease.hit(f.t,450f);fx.glow(c,f.w*.5f,f.h*.5f,min(f.w,f.h)*.26f,lime,.08f+pulse*.12f,add=true)
        fx.line(c,f.w*.12f,f.h*.73f,f.w*(.12f+.76f*Ease.clamp01(f.songProgress)),f.h*.73f,f.dp*2f,lime,.75f*a)
    }
}

class VerseTemplate : ReelTemplate("VERSE", "Verse", "Quiet literary typography with a moving margin and breathing space", 0xFFC9B7E8.toInt(), 0xFF17141D.toInt()) {
    override val bgColor=0xFF17141D.toInt();private val lavender=0xFFC9B7E8.toInt();private val white=0xFFF4F0F7.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.serifItalic,if (b.complex) 0f else .006f),b.tokens,e.box(.15f,.32f,.88f,.68f),if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.095f,Al.L,.5f,1.22f)
        val before=TU.small(ReelLayout.paint(Faces.light),b.before.lastOrNull(),e.box(.16f,.22f,.85f,.28f),e.m*.028f,Al.L);val next=TU.small(ReelLayout.paint(Faces.light),b.nextText,e.box(.16f,.76f,.85f,.83f),e.m*.03f,Al.L)
        return Comp(arrayOf(main,before,next),FloatArray(0),b.seed,arrayOf("A LITTLE SPACE TO FEEL"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.vGradient(c, f.w,f.h,0xFF25202F.toInt(),bgColor);val x=f.w*.105f
        fx.line(c,x,f.h*.18f,x,f.h*.84f,dp*1.4f,lavender,.42f);val y=f.h*(.25f+.48f*Ease.inOutSine(.5f+.5f*sin(f.clock*.35f)));fx.dot(c,x,y,dp*3f,lavender,.9f)
        fx.particles(c,f.w,f.h,12,37,f.clock,lavender,.2f,dp,dp*2.2f,.008f,.002f)
        TU.label(f,"VERSE / ${TU.pad2(f.beat.index+1)}",f.w*.16f,f.h*.13f,dp*9f,lavender,.75f,Faces.mono,.08f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inCubic(f.out);val shift=Ease.outCubic(f.seg(0f,850f))
        val prev=f.comp.b(1);if(!prev.isEmpty){fx.text(Faces.light,0f,lavender,.26f*a*(1f-shift));fx.block(c,prev,0f,-f.h*.018f*(1f-shift))}
        fx.text(Faces.serifItalic,if (f.beat.complex) 0f else .006f,white,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,115f,650f));if(p>.002f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)lavender else white,a*p);fx.wordXf(c,w,1f,1f,0f,0f,(1f-p)*w.size*.15f)}}
        val next=f.comp.b(2);if(!next.isEmpty){fx.text(Faces.light,0f,lavender,.6f*a*Ease.seg(f.t,650f,1200f));fx.block(c,next)}
    }
}

class PopArtTemplate : ReelTemplate("POPART", "Pop Art", "Comic-book panels, speech shapes and punchy halftone movement", 0xFFFFD52A.toInt(), 0xFFEF4161.toInt()) {
    override val bgColor=0xFFFFD52A.toInt();private val ink=0xFF171717.toInt();private val pink=0xFFEF4161.toInt();private val blue=0xFF28A7C7.toInt();private val white=0xFFFFF7E8.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.035f),TU.toks(b,true),e.box(.1f,.33f,.9f,.66f),if(b.kind==Beat.Kind.WORD)e.m*.23f else e.m*.12f,Al.C,.5f,1.08f)
        return Comp(arrayOf(main),FloatArray(0),b.seed,arrayOf("BAM! / KHAAS"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.halftone(c,f.w,f.h,.18f,dp)
        c.save();c.rotate(-7f,f.w*.25f,f.h*.25f);fx.rect(c,-f.w*.1f,f.h*.12f,f.w*.5f,f.h*.36f,pink,1f);c.restore()
        c.save();c.rotate(8f,f.w*.78f,f.h*.75f);fx.rect(c,f.w*.55f,f.h*.68f,f.w*1.08f,f.h*.9f,blue,1f);c.restore()
        fx.ring(c,f.w*.18f,f.h*.76f,f.w*.1f,dp*5f,ink,.75f);fx.dot(c,f.w*.18f,f.h*.76f,dp*3f,white,1f)
        TU.label(f,"THE SOUND / POP ISSUE",f.w*.5f,f.h*.13f,dp*10f,ink,.95f,Faces.black,.08f,Paint.Align.CENTER)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val q=Ease.outBack(f.seg(0f,500f));
        fx.text(Faces.black,if (f.beat.complex) 0f else -.035f,ink,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outBack(f.stag(i,b.words.size,45f,340f));if(p>.002f){fx.textColor(ink,.3f*a);fx.wordXf(c,w,1.05f,1.05f,0f,(1f-p)*w.size*.1f+f.dp*3f,(1f-p)*w.size*.1f+f.dp*3f);fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)blue else ink,a*p);fx.wordXf(c,w,.98f+.02f*q,.98f+.02f*q,0f,0f,0f)}}
        val flash=Ease.hit(f.t,220f);if(flash>.03f)fx.ring(c,f.w*.5f,f.h*.5f,min(f.w,f.h)*(.18f+.08f*(1f-flash)),f.dp*4f,pink,.65f*flash)
    }
}

class MonochromeTemplate : ReelTemplate("MONOCHROME", "Monochrome", "High-contrast black-and-white editorial with sharp negative space", 0xFFF2F2F2.toInt(), 0xFF101010.toInt()) {
    override val bgColor=0xFF101010.toInt();private val white=0xFFF2F2F2.toInt();private val black=0xFF101010.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -.045f),TU.toks(b,true),e.box(.06f,.28f,.94f,.7f),if(b.kind==Beat.Kind.WORD)e.m*.26f else e.m*.135f,Al.L,.5f,1.1f)
        val sub=TU.small(ReelLayout.paint(Faces.mono),b.nextText,e.box(.07f,.77f,.93f,.85f),e.m*.033f,Al.L,true);return Comp(arrayOf(main,sub),FloatArray(0),b.seed,arrayOf("FORM / ${TU.pad2(b.index+1)}"))}
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,black);fx.rect(c,0f,f.h*.105f,f.w,f.h*.19f,white,1f);TU.label(f,"KHAAS / FORM",f.w*.07f,f.h*.16f,dp*13f,black,1f,Faces.black,.02f)
        fx.line(c,f.w*.07f,f.h*.225f,f.w*.93f,f.h*.225f,dp*2f,white,.8f);fx.line(c,f.w*.07f,f.h*.91f,f.w*.93f,f.h*.91f,dp,white,.35f)
        TU.label(f,f.artistUp,f.w*.07f,f.h*.95f,dp*9f,white,.65f,Faces.mono,.08f);TU.label(f,f.timeText,f.w*.93f,f.h*.95f,dp*9f,white,.65f,Faces.mono,.05f,Paint.Align.RIGHT)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inCubic(f.out);val emph=b.emphasis();
        fx.text(Faces.black,if (f.beat.complex) 0f else -.045f,white,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outExpo(f.stag(i,b.words.size,70f,460f));if(p>.002f){if(i==emph||f.hasWordTiming&&f.activeWord()==i){fx.rect(c,w.x-f.dp*4f,w.top-f.dp*2f,w.x+w.w+f.dp*4f,w.bottom+f.dp*2f,white,a*p);fx.textColor(black,a*p)}else fx.textColor(white,a*p);fx.wordXf(c,w,1f,1f,0f,(1f-p)*w.size*.24f,0f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.mono,0f,white,.65f*a);fx.block(c,n)}
    }
}
