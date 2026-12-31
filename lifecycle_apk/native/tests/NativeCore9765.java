package com.lifecyclebot.engine.truth;
import java.util.*;
/** Standalone JNI contract check; the package/class name is the real Kotlin JNI symbol. */
public final class NativeCore9765 {
  static native int abi();
  static native int pumpTradeFields(byte[] input,long[] out);
  static native int readRows(byte[] json,long[] out);
  static native long slimRows(byte[] input,int len,byte[] out);
  static native int winnerMatch(double[] q,double key,double[] rows,int n,double now,int[] out);
  static native int flowRead(long[] at,double[] sol,int[] wid,byte[] flags,int n,long now,long minAge,byte timed,int[] table,double[] scratch,double[] out);
  static native int fuelRead(long[] at,byte[] flags,int n,long now,long windowMs,int[] counts,double[] out);
  static native int walletBumps(int[] wallet,double[] sol,boolean[] buy,int n,int[] keys,int[] counts,double[] totals,int[] out);
  static void require(boolean ok,String what){if(!ok)throw new AssertionError(what);}
  static Set<Integer> reference(int[] w,double[] v,boolean[] buy){
    Map<Integer,Double> gross=new HashMap<>(),net=new HashMap<>();Map<Integer,Integer> count=new HashMap<>();
    for(int i=0;i<w.length;i++){int k=w[i];if(k<0)continue;gross.put(k,gross.getOrDefault(k,0.)+v[i]);net.put(k,net.getOrDefault(k,0.)+(buy[i]?v[i]:-v[i]));count.put(k,count.getOrDefault(k,0)+1);}
    Set<Integer> out=new HashSet<>();for(int k:gross.keySet()){double n=Math.abs(net.get(k));if(count.get(k)>=6&&(n<=0.||gross.get(k)/n>50.))out.add(k);}return out;
  }
  static Set<Integer> nativeBumps(int[] w,double[] v,boolean[] b){int cap=2;while(cap<2*w.length)cap*=2;int[] out=new int[w.length];int count=walletBumps(w,v,b,w.length,new int[cap],new int[cap],new double[2*cap],out);require(count>=0&&count<=w.length,"valid native result");Set<Integer> s=new HashSet<>();for(int i=0;i<count;i++)s.add(out[i]);return s;}
  public static void main(String[] a){
    System.load(a[0]);int abi=abi();System.out.println("ABI="+abi);
    long now=1800000000000L;long[] at={now-5000,now-4000,now-3000}; double[] sol={1,0.5,0.1};int[] wid={1,2,2};byte[] flags={15,15,12};
    double[] out=new double[27]; int f=flowRead(at,sol,wid,flags,at.length,now,0,(byte)1,new int[32],new double[48],out);require(f==1,"flow result");
    double[] fuel=new double[4];int b=fuelRead(at,flags,3,now,60000,new int[60],fuel);require(b==1,"fuel result");
    byte[] json="{\"results\":[]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);long[] rows=new long[32];int r=readRows(json,rows);byte[] slim=new byte[128];long s=slimRows(new byte[]{10},1,slim);int[] near=new int[3];int c=winnerMatch(new double[14],1,new double[17],0,1,near);
    System.out.println("EXISTING="+f+":"+Arrays.toString(out)+":"+b+":"+Arrays.toString(fuel)+":"+r+":"+s+":"+c);
    if(abi<9863)return;
    Random rand=new Random(9863);int n=20000;
    for(int k=0;k<n;k++){int z=rand.nextInt(256);int[] w=new int[z];double[] v=new double[z];boolean[] buy=new boolean[z];for(int i=0;i<z;i++){w[i]=rand.nextInt(19)-1;v[i]=rand.nextInt(12)*0.1;buy[i]=rand.nextBoolean();}require(reference(w,v,buy).equals(nativeBumps(w,v,buy)),"path "+k);}
    int[] w=new int[6];Arrays.fill(w,7);double[] v={1,1,1,1,1,1};boolean[] buys={true,false,true,false,true,false};require(nativeBumps(w,v,buys).equals(Set.of(7)),"flat churn");
    require(walletBumps(w,v,buys,7,new int[16],new int[16],new double[32],new int[6])<0,"bad lengths refused");
    require(walletBumps(w,v,buys,6,new int[4],new int[4],new double[8],new int[6])<0,"insufficient table refused");
    System.out.println("WALLET_PARITY="+n+" paths; edge controls passed");
    byte[] disc={(byte)189,(byte)219,127,(byte)211,78,(byte)230,97,(byte)238};
    int[] offsets={40,48,89,97,105,113,121};
    for(int k=0;k<n;k++){
      byte[] data=new byte[rand.nextInt(315)];rand.nextBytes(data);
      if(data.length>=8&&k%4!=0)System.arraycopy(disc,0,data,0,8);
      long[] words=new long[8];int rc=pumpTradeFields(data,words);
      int expected=data.length>=113&&Arrays.equals(Arrays.copyOf(data,8),disc)?(data.length>=129?2:1):0;
      require(rc==expected,"chain status "+k);
      if(rc>0){java.nio.ByteBuffer buf=java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<7;i++)require(words[i]==(i>=5&&rc==1?0:buf.getLong(offsets[i])),"chain raw field "+k+"/"+i);
        require(words[7]==(data[56]==1?1:0),"buy flag");}
    }
    require(pumpTradeFields(disc,new long[7])<0,"bad output size");
    System.out.println("CHAIN_PARITY="+n+" byte frames; wrong discriminator, short legacy and extended events; all raw fields exact");
  }
}
