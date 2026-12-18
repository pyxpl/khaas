package com.khaas.player.reel

import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Extra editorial/motion-graphics templates. Stateless and intentionally built on the existing Reel APIs. */

class BroadsheetTemplate : ReelTemplate("BROADSHEET", "Broadsheet", "Oversized type, split columns and animated print rules", 0xFFDF342B.toInt(), 0xFFF1EBDD.toInt()) {
    override val bgColor = 0xFFF1EBDD.toInt()
    private val ink = 0xFF171717.toInt()
    private val red = 0xFFCF3028.toInt()
    override fun compose(b: Beat, e: Env): Comp {
        val box = e.box(0.07f, 0.25f, 0.93f, 0.57f)
        val head = ReelLayout.fit(ReelLayout.paint(Faces.serifBlack, if (b.complex) 0f else -0.025f), TU.toks(b, true), box,
            if (b.kind == Beat.Kind.WORD) e.m * 0.19f else e.m * 0.105f, Al.L, 0.5f, 0.98f)
        val left = TU.small(ReelLayout.paint(Faces.serif, 0f), b.before.lastOrNull(), e.box(0.07f, 0.68f, 0.47f, 0.87f), e.m * 0.045f, Al.L)
        val right = TU.small(ReelLayout.paint(Faces.serif, 0f), b.nextText, e.box(0.53f, 0.68f, 0.93f, 0.87f), e.m * 0.045f, Al.L)
        return Comp(arrayOf(head, left, right), FloatArray(0), b.seed, arrayOf("CULTURE / SOUND", TU.counter(b)))
    }
    override fun background(f: Frame) {
        val fx = f.fx; val c = f.c; val l = f.w * .07f; val r = f.w * .93f
        fx.fill(c, bgColor)
        TU2.labelFit(f, "THE DAILY SOUND", f.w / 2f, f.h * .105f, f.h * .055f, ink, 1f, Faces.serifBlack, -.015f, Paint.Align.CENTER, r-l)
        fx.line(c, l, f.h*.13f, r, f.h*.13f, f.dp*2f, ink, 1f)
        fx.line(c, l, f.h*.145f, r, f.h*.145f, f.dp*.7f, ink, .8f)
        fx.rect(c, l, f.h*.17f, l+f.w*.19f, f.h*.205f, red, .95f)
        TU.label(f, "SPECIAL EDITION", l+f.w*.012f, f.h*.195f, f.dp*9f, 0xFFFFFFFF.toInt(), 1f, Faces.mono, .08f)
        fx.line(c, l, f.h*.93f, r, f.h*.93f, f.dp, ink, .65f)
        TU2.labelFit(f, f.titleUp, l, f.h*.96f, f.dp*9f, ink, .65f, Faces.medium, .08f, Paint.Align.LEFT, (r-l)*.65f)
        TU2.labelFit(f, f.timeText, r, f.h*.96f, f.dp*9f, ink, .65f, Faces.mono, .04f, Paint.Align.RIGHT, (r-l)*.2f)
    }
    override fun foreground(f: Frame) {
        val c=f.c; val fx=f.fx; val b=f.comp.b(0); val a=1f-Ease.inCubic(f.out); val l=f.w*.07f; val r=f.w*.93f
        TU.label(f, f.comp.s(0), l, f.h*.235f, f.dp*9f, red, a, Faces.mono, .12f)
        fx.line(c,l,f.h*.245f,l+(r-l)*Ease.outExpo(f.seg(0f,520f)),f.h*.245f,f.dp*1.6f,ink,a)
        fx.text(Faces.serifBlack, if (f.beat.complex) 0f else -.02f, ink, a)
        for(i in b.words.indices){ val w=b.words[i]; val p=Ease.outCubic(f.stag(i,b.words.size,75f,440f)); if(p>.002f){ val hot=f.hasWordTiming&&f.activeWord()==i; fx.textColor(if(hot) red else ink,p*a); fx.wordXf(c,w,1f+.035f*(1f-p),1f+.035f*(1f-p),0f,0f,(1f-p)*w.size*.16f) } }
        val reveal=Ease.outCubic(f.seg(300f,850f))*a
        for(i in 1..2){ val bl=f.comp.b(i); if(!bl.isEmpty){ fx.text(Faces.serif,0f,ink,.82f*reveal); fx.block(c,bl) } }
        fx.line(c,f.w*.5f,f.h*.66f,f.w*.5f,f.h*.89f,f.dp,ink,.25f*reveal)
        fx.rect(c,l,f.h*.615f,l+(r-l)*.16f,f.h*.622f,red,reveal)
    }
}

class FlashDeskTemplate : ReelTemplate("FLASHDESK", "Flash Desk", "Breaking-news ticker with punchy kinetic headlines", 0xFFFFD400.toInt(), 0xFF101114.toInt()) {
    override val bgColor = 0xFF101114.toInt()
    private val yellow=0xFFFFD400.toInt(); private val white=0xFFF5F5F2.toInt()
    override fun compose(b: Beat,e:Env):Comp {
        val box=if(e.landscape)e.box(.08f,.22f,.72f,.78f) else e.box(.07f,.31f,.93f,.69f)
        val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -0.025f),TU.toks(b,true),box,if(b.kind==Beat.Kind.WORD)e.m*.2f else e.m*.12f,Al.L,.5f,1.02f)
        val side=TU.small(ReelLayout.paint(Faces.mono,0f),b.nextText,e.box(.08f,.79f,.92f,.87f),e.m*.035f,Al.L,true)
        return Comp(arrayOf(main,side),FloatArray(0),b.seed,arrayOf("LIVE / KHAAS DESK",TU.counter(b)))
    }
    override fun background(f:Frame){ val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.scanlines(c,f.w,f.h,.22f,dp,f.clock*4f);fx.vignette(c,f.w,f.h,.5f)
        fx.rect(c,0f,f.h*.105f,f.w,f.h*.17f,yellow,1f);TU2.labelFit(f,"KHAAS  /  LIVE",f.w*.06f,f.h*.15f,dp*15f,bgColor,1f,Faces.black,.05f,Paint.Align.LEFT,f.w*.55f)
        TU2.labelFit(f,"MUSIC BULLETIN",f.w*.94f,f.h*.15f,dp*10f,bgColor,.85f,Faces.mono,.06f,Paint.Align.RIGHT,f.w*.32f)
        fx.rect(c,0f,f.h*.91f,f.w,f.h,yellow,1f);TU2.labelFit(f,f.nowPlayingTitle,f.w*.05f,f.h*.965f,dp*10f,bgColor,1f,Faces.mono,.04f,Paint.Align.LEFT,f.w*.9f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val x=f.w*.07f
        TU.label(f,f.comp.s(0),x,f.h*.245f,f.dp*10f,yellow,a,Faces.mono,.1f)
        fx.rect(c,x,f.h*.27f,x+f.w*.13f,f.h*.278f,yellow,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outBack(f.stag(i,b.words.size,55f,360f));if(p>.003f){val hot=f.hasWordTiming&&f.activeWord()==i;fx.textColor(if(hot)yellow else white,a*p);fx.wordXf(c,w,1f+.07f*(1f-p),1f+.07f*(1f-p),0f,(1f-p)*w.size*.12f,0f)}}
        val bl=f.comp.b(1);if(!bl.isEmpty){fx.text(Faces.mono,0f,white,.7f*a*Ease.seg(f.t,500f,850f));fx.block(c,bl)}
        val pulse=.5f+.5f*sin(f.clock*5f);fx.dot(c,f.w*.92f,f.h*.235f,f.dp*(3f+2f*pulse),yellow,a)
    }
}

class ArchiveCutTemplate : ReelTemplate("ARCHIVECUT", "Archive Cut", "Aged paper, archive labels and typewriter reveals", 0xFFB88A4A.toInt(), 0xFF28231D.toInt()) {
    override val bgColor=0xFFE8DCC2.toInt(); private val ink=0xFF30271F.toInt(); private val rust=0xFF9E4935.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.serifBlack,0f),TU.toks(b,false),e.box(.1f,.31f,.9f,.66f),if(b.kind==Beat.Kind.WORD)e.m*.18f else e.m*.095f,Al.C,.5f,1.18f)
        val quote=TU.small(ReelLayout.paint(Faces.serifItalic,0f),b.before.lastOrNull(),e.box(.14f,.72f,.86f,.84f),e.m*.04f,Al.C)
        return Comp(arrayOf(main,quote),FloatArray(0),b.seed,arrayOf("ARCHIVE NO. "+TU.pad2(b.index+1))) }
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;fx.fill(c,bgColor);fx.grain(c,f.w,f.h,.18f,f.frameNo/4);fx.vignette(c,f.w,f.h,.28f)
        fx.rect(c,f.w*.055f,f.h*.07f,f.w*.945f,f.h*.93f,ink,.035f);fx.line(c,f.w*.1f,f.h*.17f,f.w*.9f,f.h*.17f,dp,ink,.5f)
        TU2.labelFit(f,"KHAAS SOUND ARCHIVE",f.w*.5f,f.h*.13f,dp*13f,ink,1f,Faces.serifBlack,.03f,Paint.Align.CENTER,f.w*.8f)
        c.save();c.rotate(-8f,f.w*.79f,f.h*.23f);fx.rect(c,f.w*.68f,f.h*.19f,f.w*.9f,f.h*.27f,rust,.13f);fx.line(c,f.w*.68f,f.h*.19f,f.w*.9f,f.h*.19f,dp*1.4f,rust,.65f);fx.line(c,f.w*.68f,f.h*.27f,f.w*.9f,f.h*.27f,dp*1.4f,rust,.65f);c.restore()
        TU2.labelFit(f,"ISSUED "+f.timeText,f.w*.1f,f.h*.9f,dp*9f,ink,.65f,Faces.mono,.06f,Paint.Align.LEFT,f.w*.4f);TU2.labelFit(f,f.artistUp,f.w*.9f,f.h*.9f,dp*9f,ink,.65f,Faces.mono,.04f,Paint.Align.RIGHT,f.w*.4f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inCubic(f.out);fx.text(Faces.serifBlack,0f,ink,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,85f,520f));if(p>.003f){fx.textColor(if(f.hasWordTiming&&f.activeWord()==i)rust else ink,p*a);fx.word(c,w,0f,(1f-p)*w.size*.1f)}}
        val q=f.comp.b(1);if(!q.isEmpty){fx.text(Faces.serifItalic,0f,ink,.75f*Ease.seg(f.t,450f,900f)*a);fx.block(c,q)}
        val bar=Ease.outCubic(f.seg(0f,700f));fx.rect(c,f.w*.18f,f.h*.685f,f.w*.18f+f.w*.64f*bar,f.h*.689f,rust,a)
    }
}

class SwissGridTemplate : ReelTemplate("SWISSGRID", "Swiss Grid", "Modern grid typography, precise rules and modular motion", 0xFFEF4B35.toInt(), 0xFFF4F1EA.toInt()) {
    override val bgColor=0xFFF4F1EA.toInt();private val ink=0xFF171717.toInt();private val accent=0xFFEF4B35.toInt()
    override fun compose(b:Beat,e:Env):Comp {val main=ReelLayout.fit(ReelLayout.paint(Faces.black,if (b.complex) 0f else -0.02f),TU.toks(b,true),e.box(.09f,.32f,.91f,.68f),if(b.kind==Beat.Kind.WORD)e.m*.19f else e.m*.105f,Al.L,.5f,1.04f)
        val next=TU.small(ReelLayout.paint(Faces.mono,0f),b.nextText,e.box(.09f,.77f,.91f,.85f),e.m*.03f,Al.L,true)
        return Comp(arrayOf(main,next),FloatArray(0),b.seed,arrayOf("K / "+TU.pad2(b.index+1))) }
    override fun background(f:Frame){val fx=f.fx;val c=f.c;val dp=f.dp;val l=f.w*.09f;val r=f.w*.91f;fx.fill(c,bgColor)
        for(i in 0..4){val x=l+(r-l)*i/4f;fx.line(c,x,f.h*.18f,x,f.h*.88f,dp*.65f,ink,.11f)}
        fx.line(c,l,f.h*.2f,r,f.h*.2f,dp,ink,.8f);fx.line(c,l,f.h*.72f,r,f.h*.72f,dp,ink,.8f)
        fx.rect(c,l,f.h*.105f,l+f.w*.09f,f.h*.16f,accent,1f);TU.label(f,"KHAAS / MOTION TYPE",l+f.w*.12f,f.h*.145f,dp*10f,ink,.9f,Faces.mono,.08f)
        TU2.labelFit(f,f.timeText,r,f.h*.145f,dp*10f,ink,.7f,Faces.mono,.04f,Paint.Align.RIGHT,r-l)
        TU2.labelFit(f,f.artistUp,l,f.h*.92f,dp*9f,ink,.65f,Faces.mono,.08f,Paint.Align.LEFT,(r-l)*.6f)
    }
    override fun foreground(f:Frame){val fx=f.fx;val c=f.c;val b=f.comp.b(0);val a=1f-Ease.inQuad(f.out);val l=f.w*.09f
        TU.label(f,f.comp.s(0),l,f.h*.27f,f.dp*11f,accent,a,Faces.mono,.12f)
        fx.line(c,l,f.h*.285f,l+(f.w*.82f)*Ease.outCubic(f.seg(0f,550f)),f.h*.285f,f.dp*2f,accent,a)
        for(i in b.words.indices){val w=b.words[i];val p=Ease.outCubic(f.stag(i,b.words.size,65f,420f));if(p>.003f){val hot=f.hasWordTiming&&f.activeWord()==i;fx.textColor(if(hot)accent else ink,p*a);fx.wordXf(c,w,1f,1f,0f,(1f-p)*w.size*.16f,0f)}}
        val n=f.comp.b(1);if(!n.isEmpty){fx.text(Faces.mono,0f,ink,.65f*a*Ease.seg(f.t,480f,850f));fx.block(c,n)}
        val pulse=Ease.outCubic(f.seg(120f,650f));fx.rect(c,l,f.h*.75f,l+f.w*.82f*pulse,f.h*.755f,accent,.8f*a)
    }
}
