"use strict";

async function resource(path) {
    const response = await fetch(path);
    if (!response.ok) throw Error("asset");
    return response;
}

// motion3 段包含直线、贝塞尔、阶跃和反向阶跃。时间轴也允许非线性控制点。
function sample(points, time) {
    let x = points[0], y = points[1];
    for (let i = 2; i < points.length;) {
        const type = points[i++];
        const end = type === 1 ? i + 4 : i;
        const u = points[end], v = points[end + 1];
        if (time < u) {
            if (type === 2) return y;
            if (type === 3) return v;
            if (type === 0) return y + (v-y) * (time-x) / (u-x);
            const cubic = (a,b,c,d,t) => a*(1-t)**3 + 3*b*t*(1-t)**2 + 3*c*t*t*(1-t) + d*t*t*t;
            let lo = 0, hi = 1;
            for (let j = 0; j < 10; ++j) {
                const t = (lo+hi)/2;
                if (cubic(x,points[i],points[i+2],u,t) < time) lo = t;
                else hi = t;
            }
            return cubic(y,points[i+1],points[i+3],v,(lo+hi)/2);
        }
        x = u;
        y = v;
        i = end + 2;
    }
    return y;
}

async function startActor() {
    if (typeof PurismCore === "undefined" || typeof _em === "undefined" || !_em.calledRun)
        throw Error("runtime");
    const config = await (await resource("config")).json();
    const data = await (await resource("moc")).arrayBuffer();
    if (!PurismCore.Moc.prototype.hasMocConsistency(data)) throw Error("MOC3");
    const moc = PurismCore.Moc.fromArrayBuffer(data);
    const model = moc && PurismCore.Model.fromMoc(moc);
    if (!model) throw Error("model");
    const canvas = document.querySelector("canvas");
    const render = await createRenderer(canvas,model,config);
    const p = model.parameters;
    const parameter = new Map(p.ids.map((id,i)=>[id,i]));
    // 旧版模型常用 PARAM_ANGLE_X 等参数名。原名优先，仅为缺失的标准参数补别名。
    for (const [i,id] of p.ids.entries()) {
        if (!id.startsWith("PARAM_")) continue;
        const alias = id === "PARAM_TERE" ? "ParamCheek" :
            id.toLowerCase().replace(/(^|_)([a-z])/g, (_,sep,letter) => letter.toUpperCase());
        if (!parameter.has(alias)) parameter.set(alias,i);
    }
    const part = new Map(model.parts.ids.map((id,i)=>[id,i]));
    const defaults = model.parts.opacities.slice();
    const lips = config.lips.length ? config.lips : ["ParamMouthOpenY","PARAM_MOUTH_OPEN_Y"];
    const quietLips = new Set([...lips, "ParamMouthOpenY", "PARAM_MOUTH_OPEN_Y"]);
    const eyes = config.eyes.length ? config.eyes : ["ParamEyeLOpen","ParamEyeROpen"];
    const set = (id,value) => {
        const i = parameter.get(id);
        if (i !== undefined && Number.isFinite(value))
            p.values[i] = Math.min(p.maximumValues[i], Math.max(p.minimumValues[i], value));
    };
    const request = async (type,index) => {
        if (index < 0) return null;
        const clip = await (await resource(type + "/" + index)).json();
        if (type === "motion") {
            if (!(clip.Meta.Duration > 0) || !Array.isArray(clip.Curves) ||
                clip.Curves.some(c => !Array.isArray(c.Segments) || !c.Segments.every(Number.isFinite)))
                throw Error("motion");
        } else if (!Array.isArray(clip.Parameters) || clip.Parameters.some(p => !Number.isFinite(p.Value))) {
            throw Error("expression");
        }
        return clip;
    };
    // 只保留最近使用的几个片段，避免每次眨眼、停顿都重新读取相同的表情。
    const cache = new Map();
    const load = (type,index) => {
        if (index < 0) return null;
        const key = type + index;
        if (!cache.has(key)) {
            if (cache.size >= 8) cache.delete(cache.keys().next().value);
            cache.set(key, request(type,index).catch(error => { cache.delete(key); throw error; }));
        }
        return cache.get(key);
    };
    const idles = config.idles || [];
    let idleIndex = 0, idleTime = 0;
    let idle = idles.length ? await load("motion",idles[0]).catch(()=>null) : null;
    const cycleIdle = () => {
        if (idles.length < 2) return;
        idleIndex = (idleIndex + 1) % idles.length;
        load("motion",idles[idleIndex]).then(clip => { idle = clip; }).catch(()=>{});
    };

    let motion, expression, faceCue = "", gesture = "", preview = false;
    let version = 0, listening = true, mouth = -1, stopped = false, last = -100;
    let clock = 0, elapsed = 0, pauseUntil = 0, side = 1, strength = 1;
    let nextBlink = 2.4, lastClip = -1, lastClipTime = -10;
    const recent = new Map();
    window.actor = {
        async perform(name, face, action, move = name, hold = 0, testing = false, pinned = false, quiet = false) {
            listening = quiet;
            const id = ++version;
            // 标点只减缓当前动作，保留上一句的姿势和表情。
            if (!testing && move === "PAUSE" && action === -1 && name === faceCue) {
                pauseUntil = clock + hold/1000;
                return;
            }
            const repeat = !testing && clock - (recent.has(move) ? recent.get(move) : -10) < 3.5;
            if (!testing && !pinned && action >= 0 && action === lastClip && clock-lastClipTime < 4) action = -1;
            const safe = (type,index) => index < 0 ? null : load(type,index).catch(()=>{
                if (id === version) document.title = "clip-"+id;
                return null;
            });
            const clips = await Promise.all([safe("expression",face),safe("motion",action)]);
            if (id !== version) return;
            [expression,motion] = clips;
            if (motion && !testing) { lastClip = action; lastClipTime = clock; }
            if (!testing) recent.set(move,clock);
            preview = testing;
            faceCue = face === -2 ? "" : name;
            gesture = action === -2 ? "" : move;
            strength = testing ? 1 : (repeat ? .52 : .88) + Math.random()*.16;
            side = testing ? 1 : -side;
            elapsed = 0;
            pauseUntil = clock + (move === "PAUSE" && !motion ? (hold || 600)/1000 : 0);
        },
        mouth(value) { mouth = value; },
        pause(value) { stopped = value; last = -100; }
    };

    function applyClip(clip,t) {
        for (const curve of clip.Curves) {
            const v = sample(curve.Segments,t);
            if (curve.Target === "Parameter") set(curve.Id,v);
            if (curve.Target === "PartOpacity" && part.has(curve.Id)) model.parts.opacities[part.get(curve.Id)] = v;
            if (curve.Target === "Model" && curve.Id === "EyeBlink") for (const eye of eyes) set(eye,v);
        }
    }
    const value = id => p.values[parameter.get(id)] || 0;
    const add = (id,delta) => set(id,value(id)+delta);
    function brows(amount) {
        add("ParamBrowLY",amount);
        add("ParamBrowRY",amount);
    }
    function closeEyes(amount) {
        for (const eye of eyes) set(eye,value(eye)*(1-amount));
    }
    function applyFace(weight) {
        if (expression) {
            for (const item of expression.Parameters) {
                const base = value(item.Id);
                const target = item.Blend==="Overwrite" ? item.Value :
                    item.Blend==="Multiply" ? base*item.Value : base+item.Value;
                set(item.Id,base + (target-base)*weight);
            }
        } else {
            switch (faceCue) {
                case "JOY": case "SHY": case "LAUGH":
                    add("ParamMouthForm",.9*weight);
                    add("ParamCheek",(faceCue==="SHY" ? 1 : .25)*weight);
                    add("ParamEyeLSmile",weight);
                    add("ParamEyeRSmile",weight);
                    if (faceCue==="LAUGH") closeEyes(.86*weight);
                    break;
                case "SAD": case "ANGER": case "WORRY":
                    add("ParamMouthForm",-.85*weight);
                    add("ParamBrowLForm",(faceCue==="ANGER" ? -1 : .8)*weight);
                    add("ParamBrowRForm",(faceCue==="ANGER" ? -1 : .8)*weight);
                    brows((faceCue==="ANGER" ? -.45 : .28)*weight);
                    break;
                case "SURPRISE":
                    brows(weight);
                    add("ParamMouthOpenY",.45*weight);
                    add("ParamEyeBallForm",-weight);
                    break;
                case "CONFUSED": case "THINK":
                    add("ParamBrowLY",.7*weight);
                    add("ParamBrowRY",-.2*weight);
                    add("ParamMouthForm",-.32*weight);
                    break;
                case "RELIEF": case "TIRED":
                    closeEyes((faceCue==="TIRED" ? .55 : .23)*weight);
                    add("ParamMouthForm",(faceCue==="TIRED" ? -.3 : .55)*weight);
                    break;
            }
        }
    }
    // 缺少专用动作时，在待机参数之上叠加短动作。用缓入缓出回到当时的待机位置。
    function applyGesture(t) {
        const duration = gesture==="BLINK" ? .28 : gesture==="WINK" ? .55 :
            gesture==="NOD" || gesture==="SURPRISE" ? .82 : gesture==="SIGH" ? 1.65 : 1.25;
        if (t >= duration) return;
        const phase = Math.PI*t/duration;
        const wave = strength*Math.sin(phase);
        const turn = side*wave;
        switch (gesture) {
            case "NOD":
                add("ParamAngleY",-18*wave*Math.sin(phase*1.6));
                add("ParamBodyAngleY",-3*wave);
                break;
            case "SHAKE": add("ParamAngleX",19*turn*Math.sin(phase*4)); break;
            case "TILT": case "CONFUSED": add("ParamAngleZ",18*turn); break;
            case "DOWN": case "SHY": case "SAD":
                add("ParamAngleY",-(gesture==="DOWN" ? 23 : 13)*wave);
                add("ParamEyeBallY",-.55*wave);
                if (gesture==="SHY") add("ParamEyeBallX",.55*turn);
                break;
            case "AWAY": case "THINK":
                add("ParamEyeBallX",.92*turn);
                add("ParamAngleX",(gesture==="AWAY" ? 21 : 9)*turn);
                add("ParamEyeBallY",(gesture==="AWAY" ? -.22 : .56)*wave);
                break;
            case "BLINK": case "CLOSE": closeEyes(Math.min(1,Math.sin(phase)*1.75)); break;
            case "WINK":
                set(side>0 ? "ParamEyeLOpen" : "ParamEyeROpen",1-Math.min(1,Math.sin(phase)*1.8));
                add("ParamAngleZ",8*turn);
                break;
            case "SIGH": case "RELIEF": case "TIRED":
                add("ParamAngleY",-12*wave);
                add("ParamBodyAngleY",-5*wave);
                add("ParamBreath",.48*Math.sin(2*phase));
                closeEyes(.78*wave);
                break;
            case "LAUGH":
                add("ParamBodyAngleY",5*wave*Math.sin(phase*6));
                add("ParamAngleY",6*wave*Math.sin(phase*6));
                add("ParamMouthOpenY",.6*wave);
                break;
            case "JOY": add("ParamAngleZ",6*turn); add("ParamAngleY",5*wave); break;
            case "SURPRISE": add("ParamAngleY",17*wave); add("ParamBodyAngleY",5*wave); break;
            case "ANGER": add("ParamAngleY",-9*wave); add("ParamBodyAngleX",4*turn); break;
            case "WORRY": add("ParamEyeBallX",.55*turn*Math.sin(phase*3)); break;
        }
    }
    const previous = p.values.slice();
    function animate(dt) {
        clock += dt;
        const step = clock < pauseUntil ? dt*.12 : dt;
        elapsed += step;
        idleTime += step;
        if (idleTime >= (idle && idle.Meta.Duration || 6)) {
            idleTime = 0;
            cycleIdle();
        }
        p.values.set(p.defaultValues);
        model.parts.opacities.set(defaults);
        set("ParamBreath",.5+.45*Math.sin(clock*1.7));
        set("ParamAngleZ",Math.sin(clock*1.2)*2);
        if (idle) applyClip(idle,idleTime);
        if (motion && elapsed < motion.Meta.Duration) applyClip(motion,elapsed);
        if (clock > nextBlink+.14) nextBlink = clock + 2.5 + Math.random()*3.2;
        const weight = preview ? 1 : Math.max(0,Math.min(1,(3.8-elapsed)/1.2));
        if (weight>0) applyFace(weight);
        if (!motion) applyGesture(elapsed);
        if (clock < pauseUntil && !motion) add("ParamEyeBallY",-.22);
        // 平滑切换表情和姿势，眨眼和语音最后覆盖，避免拖慢口型。
        const blend = 1-Math.exp(-dt*15);
        for (let i=0; i<p.values.length; ++i) {
            previous[i] += (p.values[i]-previous[i])*blend;
            p.values[i] = previous[i];
        }
        if (Math.abs(clock-nextBlink)<.14) closeEyes(1-Math.abs(clock-nextBlink)/.14);
        // 待机动画也可能带说话曲线，听对方说话时在所有动画之后覆盖嘴部。
        if (listening) {
            for (const id of quietLips) set(id,0);
            const form = parameter.get("ParamMouthForm");
            if (form !== undefined) p.values[form] = p.defaultValues[form];
        } else if (mouth >= 0) {
            // 描写段和静音段同时压住动作文件中的标准开口曲线，保留微笑等表情。
            for (const id of mouth === 0 ? quietLips : lips) set(id,mouth);
        }
        model.update();
        render();
    }
    function frame(ms) {
        if (!stopped && ms-last>=32) {
            const dt = last < 0 ? .033 : Math.min(.25,(ms-last)/1000);
            last=ms;
            try { animate(dt); }
            catch (_) { document.title="failed-render"; return; }
        }
        requestAnimationFrame(frame);
    }
    canvas.addEventListener("webglcontextlost",()=>{stopped=true; document.title="failed-gpu";});
    animate(.1);
    document.title="ready";
    requestAnimationFrame(frame);
}
startActor().catch(error => {
    const reason = error.message;
    document.title = "failed-" + (["runtime","texture","gpu","asset","MOC3","model"].includes(reason)
        ? reason : "render");
});
