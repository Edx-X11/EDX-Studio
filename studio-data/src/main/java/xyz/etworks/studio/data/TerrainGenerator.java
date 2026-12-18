package xyz.etworks.studio.data;

import java.util.Objects;

/** Clean-room deterministic heightfield generator using seeded multi-octave value noise. */
public final class TerrainGenerator {
    public enum Biome { PLAINS(3,0.65f,0.72f), HIGHLANDS(18,0.45f,0.55f), ALPINE(30,0.22f,0.34f), MARSH(2,0.72f,0.95f);final float amplitude,temp,moisture;Biome(float a,float t,float m){amplitude=a;temp=t;moisture=m;} }
    public record Chunk(int originX,int originZ,int width,int depth,int[] heights,float[] temperature,float[] moisture) {
        public Chunk { heights=heights.clone();temperature=temperature.clone();moisture=moisture.clone();int n=Math.multiplyExact(width,depth);if(heights.length!=n||temperature.length!=n||moisture.length!=n)throw new IllegalArgumentException("Terrain arrays must match dimensions"); }
        @Override public int[] heights(){return heights.clone();}@Override public float[] temperature(){return temperature.clone();}@Override public float[] moisture(){return moisture.clone();}
        public int heightAt(int x,int z){return heights[z*width+x];}
    }
    public Chunk generate(long seed,int originX,int originZ,int width,int depth,Biome biome){Objects.requireNonNull(biome);if(width<1||depth<1||width>1024||depth>1024)throw new IllegalArgumentException("Chunk dimensions must be between 1 and 1024");int n=Math.multiplyExact(width,depth);int[] heights=new int[n];float[] temp=new float[n],wet=new float[n];for(int z=0;z<depth;z++)for(int x=0;x<width;x++){int wx=originX+x,wz=originZ+z,i=z*width+x;double broad=fractal(seed,wx/96.0,wz/96.0,5), detail=fractal(seed^0x9E3779B97F4A7C15L,wx/24.0,wz/24.0,4), ridge=1-Math.abs(fractal(seed^0xD1B54A32D192ED03L,wx/160.0,wz/160.0,3));double relief=biome.amplitude*(broad*.68+detail*.18+(ridge-.5)*.14);heights[i]=Math.max(1,Math.min(255,(int)Math.round(64+relief)));temp[i]=clamp(biome.temp-(heights[i]-64)/180f+(float)fractal(seed+47,wx/420.0,wz/420.0,3)*.12f);wet[i]=clamp(biome.moisture+(float)fractal(seed+113,wx/360.0,wz/360.0,3)*.16f);}return new Chunk(originX,originZ,width,depth,heights,temp,wet);}
    private static double fractal(long seed,double x,double z,int octaves){double value=0,weight=0,amplitude=.5;for(int o=0;o<octaves;o++){value+=valueNoise(seed+o*0x9E3779B97F4A7C15L,x,z)*amplitude;weight+=amplitude;amplitude*=.5;x*=2.03;z*=2.03;}return value/weight;}
    private static double valueNoise(long seed,double x,double z){int ix=(int)Math.floor(x),iz=(int)Math.floor(z);double fx=smooth(x-ix),fz=smooth(z-iz);double a=hash(seed,ix,iz),b=hash(seed,ix+1,iz),c=hash(seed,ix,iz+1),d=hash(seed,ix+1,iz+1);return (mix(mix(a,b,fx),mix(c,d,fx),fz)*2)-1;}
    private static double hash(long seed,int x,int z){long n=seed^((long)x*0x632BE59BD9B4E019L)^((long)z*0x9E3779B185EBCA87L);n=(n^(n>>>30))*0xBF58476D1CE4E5B9L;n=(n^(n>>>27))*0x94D049BB133111EBL;n^=n>>>31;return (n>>>11)*0x1.0p-53;}
    private static double smooth(double t){return t*t*(3-2*t);}private static double mix(double a,double b,double t){return a+(b-a)*t;}private static float clamp(float v){return Math.max(0,Math.min(1,v));}
}
