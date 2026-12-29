"use strict";

// 部分 Android WebView 的根元素高度为零。可见区域和 WebGL 绘图缓冲区需分别设置。
function fitActorCanvas() {
    const canvas = document.querySelector("canvas");
    canvas.style.width = innerWidth + "px";
    canvas.style.height = innerHeight + "px";
}
window.addEventListener("resize", fitActorCanvas);
fitActorCanvas();

// 使用模型的绘制顺序和剪切蒙版，输出预乘透明颜色供安卓界面叠加。
async function createRenderer(canvas, model, config) {
    const gl = canvas.getContext("webgl", {alpha:true, stencil:true, antialias:false, premultipliedAlpha:true});
    if (!gl || !gl.getContextAttributes() || !gl.getContextAttributes().stencil) throw Error("gpu");
    const program = gl.createProgram();
    function shader(type, source) {
        const s = gl.createShader(type);
        gl.shaderSource(s, source);
        gl.compileShader(s);
        if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw Error("gpu");
        gl.attachShader(program, s);
    }
    shader(gl.VERTEX_SHADER, `
        attribute vec2 position, uv;
        uniform vec2 scale, offset;
        varying vec2 tex;
        void main(){
            gl_Position=vec4(position*scale+offset,0.,1.);
            tex=vec2(uv.x,1.-uv.y);
        }`);
    shader(gl.FRAGMENT_SHADER, `
        precision mediump float;
        varying vec2 tex;
        uniform sampler2D image;
        uniform vec3 multiply, screen;
        uniform float opacity;
        void main(){
            vec4 c=texture2D(image,tex);
            if(c.a<0.005) discard;
            vec3 rgb=c.rgb*multiply;
            rgb=rgb+screen-rgb*screen;
            gl_FragColor=vec4(rgb,1.)*(c.a*opacity);
        }`);
    gl.linkProgram(program);
    if (!gl.getProgramParameter(program,gl.LINK_STATUS)) throw Error("gpu");
    gl.useProgram(program);
    const vertex=gl.getAttribLocation(program,"position"), uv=gl.getAttribLocation(program,"uv");
    gl.enableVertexAttribArray(vertex);
    gl.enableVertexAttribArray(uv);
    const uniform = name => gl.getUniformLocation(program,name);
    const scale=uniform("scale"), offset=uniform("offset"), opacity=uniform("opacity");
    const multiply=uniform("multiply"), screen=uniform("screen");
    // 逐张上传。驱动声明的最大尺寸不保证当前有足够显存，上传失败再降一级。
    const maxSize=Math.min(config.textureLimit,gl.getParameter(gl.MAX_TEXTURE_SIZE));
    const textures=[];
    async function upload(index,limit) {
        const image=new Image();
        await new Promise((resolve,reject) => {
            image.onload=resolve;
            image.onerror=()=>reject(Error("texture"));
            image.src="texture/"+index+"/"+limit;
        });
        const t=gl.createTexture();
        gl.bindTexture(gl.TEXTURE_2D,t);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
        try {
            gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,image);
            if (gl.getError()!==gl.NO_ERROR) throw Error("texture");
            return t;
        } catch (e) {
            gl.deleteTexture(t);
            throw Error("texture");
        }
    }
    for (let i=0; i<config.textures; ++i) {
        try {
            textures.push(await upload(i,maxSize));
        } catch (e) {
            if (gl.isContextLost()) throw Error("gpu");
            if (maxSize<=1024) throw e;
            textures.push(await upload(i,Math.floor(maxSize/2)));
        }
    }
    const d=model.drawables, info=model.canvasinfo;
    const order=Array.from({length:d.count},(_,i)=>i);
    function buffer(target,data) {
        const b=gl.createBuffer();
        gl.bindBuffer(target,b);
        gl.bufferData(target,data,gl.STATIC_DRAW);
        return b;
    }
    const meshes=order.map(i => ({
        uv:buffer(gl.ARRAY_BUFFER,d.vertexUvs[i]),
        index:buffer(gl.ELEMENT_ARRAY_BUFFER,d.indices[i]),
        masks:Array.from(d.masks[i] || []),
        tint:d.multiplyColors.subarray(i*4,i*4+3),
        light:d.screenColors.subarray(i*4,i*4+3)
    }));
    const stream=gl.createBuffer();
    if (gl.getError()!==gl.NO_ERROR || !order.length || order.some(i=>!textures[d.textureIndices[i]])) throw Error("mesh");
    function draw(i,mask) {
        const m=meshes[i], flags=d.constantFlags[i];
        gl.bindTexture(gl.TEXTURE_2D,textures[d.textureIndices[i]]);
        gl.uniform1f(opacity,mask?1:d.opacities[i]);
        gl.uniform3fv(multiply,m.tint);
        gl.uniform3fv(screen,m.light);
        if(flags & 4) gl.disable(gl.CULL_FACE);
        else gl.enable(gl.CULL_FACE);
        if(flags & 1) gl.blendFuncSeparate(gl.ONE,gl.ONE,gl.ZERO,gl.ONE);
        else if(flags & 2) gl.blendFuncSeparate(gl.DST_COLOR,gl.ONE_MINUS_SRC_ALPHA,gl.ZERO,gl.ONE);
        else gl.blendFunc(gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
        gl.bindBuffer(gl.ARRAY_BUFFER,stream);
        gl.bufferData(gl.ARRAY_BUFFER,d.vertexPositions[i],gl.STREAM_DRAW);
        gl.vertexAttribPointer(vertex,2,gl.FLOAT,false,0,0);
        gl.bindBuffer(gl.ARRAY_BUFFER,m.uv);
        gl.vertexAttribPointer(uv,2,gl.FLOAT,false,0,0);
        gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,m.index);
        gl.drawElements(gl.TRIANGLES,d.indexCounts[i],gl.UNSIGNED_SHORT,0);
    }
    gl.enable(gl.BLEND);
    return function render() {
        const ratio=Math.min(devicePixelRatio,1440/Math.max(1,innerWidth,innerHeight));
        const w=Math.max(1,Math.round(innerWidth*ratio)), h=Math.max(1,Math.round(innerHeight*ratio));
        if (canvas.width!==w || canvas.height!==h) {
            canvas.width=w;
            canvas.height=h;
            gl.viewport(0,0,w,h);
        }
        const k=2*Math.min(w/info.CanvasWidth,h/info.CanvasHeight);
        gl.uniform2f(scale,k*info.PixelsPerUnit/w,k*info.PixelsPerUnit/h);
        gl.uniform2f(offset,k*(info.CanvasOriginX-info.CanvasWidth/2)/w,k*(info.CanvasHeight/2-info.CanvasOriginY)/h);
        gl.clear(gl.COLOR_BUFFER_BIT);
        order.sort((a,b)=>model.renderOrders[a]-model.renderOrders[b]);
        let lastMask=null;
        for(const i of order) {
            if(!(d.dynamicFlags[i]&1) || !d.indexCounts[i] || d.opacities[i]<=0) continue;
            const masks=meshes[i].masks;
            if(masks.length) {
                gl.enable(gl.STENCIL_TEST);
                if(!lastMask || lastMask.length!==masks.length || masks.some((v,j)=>lastMask[j]!==v)) {
                    gl.clear(gl.STENCIL_BUFFER_BIT);
                    gl.colorMask(false,false,false,false);
                    gl.stencilFunc(gl.ALWAYS,1,255);
                    gl.stencilOp(gl.KEEP,gl.KEEP,gl.REPLACE);
                    for(const mask of masks) draw(mask,true);
                    gl.colorMask(true,true,true,true);
                    gl.stencilOp(gl.KEEP,gl.KEEP,gl.KEEP);
                    lastMask=masks;
                }
                gl.stencilFunc(gl.EQUAL,(d.constantFlags[i]&8)?0:1,255);
            } else gl.disable(gl.STENCIL_TEST);
            draw(i,false);
        }
    };
}
