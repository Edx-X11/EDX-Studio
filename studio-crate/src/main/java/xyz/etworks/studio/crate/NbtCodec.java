package xyz.etworks.studio.crate;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Clean-room codec for the standard Java Edition Named Binary Tag stream format. */
public final class NbtCodec {
    public enum Type {
        END(0), BYTE(1), SHORT(2), INT(3), LONG(4), FLOAT(5), DOUBLE(6),
        BYTE_ARRAY(7), STRING(8), LIST(9), COMPOUND(10), INT_ARRAY(11), LONG_ARRAY(12);
        private final int id;
        Type(int id) { this.id = id; }
        public int id() { return id; }
        static Type fromId(int id) throws IOException {
            for (Type type : values()) if (type.id == id) return type;
            throw new IOException("Unknown NBT tag type: " + id);
        }
    }
    public record Tag(String name, Type type, Object value) {
        public Tag {
            name = Objects.requireNonNullElse(name, ""); Objects.requireNonNull(type);
            if (type == Type.END) value = null;
            else Objects.requireNonNull(value, "NBT value");
            if (type == Type.COMPOUND) value = List.copyOf(castTags(value));
            if (type == Type.LIST) {
                List<Tag> tags = List.copyOf(castTags(value));
                Type element = tags.isEmpty() ? Type.END : tags.getFirst().type();
                if (tags.stream().anyMatch(tag -> tag.type() != element)) throw new IllegalArgumentException("NBT lists must contain a single tag type");
                value = tags;
            }
        }
        public List<Tag> children() { return castTags(value); }
        @SuppressWarnings("unchecked") private static List<Tag> castTags(Object value) {
            if (!(value instanceof List<?>)) throw new IllegalArgumentException("Expected a list of NBT tags");
            return (List<Tag>) value;
        }
        public static Tag compound(String name, Tag... children) { return new Tag(name, Type.COMPOUND, List.of(children)); }
    }
    public enum Compression { NONE, GZIP }
    private static final int MAX_ARRAY_LENGTH = 64 * 1024 * 1024;

    public Tag read(Path source) throws IOException { try (InputStream input = Files.newInputStream(source)) { return read(input); } }
    public Tag read(InputStream input) throws IOException {
        PushbackInputStream sniff = new PushbackInputStream(new BufferedInputStream(input), 2);
        byte[] signature = sniff.readNBytes(2); sniff.unread(signature);
        InputStream decoded = signature.length == 2 && (signature[0] & 255) == 0x1f && (signature[1] & 255) == 0x8b
            ? new GZIPInputStream(sniff) : sniff;
        DataInputStream data = new DataInputStream(decoded);
        Type rootType = Type.fromId(data.readUnsignedByte());
        if (rootType == Type.END) throw new IOException("An NBT root cannot be TAG_End");
        Tag root = readPayload(readNbtString(data), rootType, data, 0);
        if (data.read() != -1) throw new IOException("Trailing bytes after NBT root");
        return root;
    }
    public void write(OutputStream output, Tag root, Compression compression) throws IOException {
        Objects.requireNonNull(root); Objects.requireNonNull(compression);
        if (root.type() == Type.END) throw new IOException("An NBT root cannot be TAG_End");
        OutputStream wrapped = compression == Compression.GZIP ? new GZIPOutputStream(output) : output;
        DataOutputStream data = new DataOutputStream(wrapped);
        data.writeByte(root.type().id()); writeNbtString(data,root.name()); writePayload(root, data, 0); data.flush();
        if (wrapped instanceof GZIPOutputStream gzip) gzip.finish();
    }
    public byte[] write(Tag root, Compression compression) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(); write(output, root, compression); return output.toByteArray();
    }

    private Tag readPayload(String name, Type type, DataInputStream in, int depth) throws IOException {
        if (depth > 512) throw new IOException("NBT nesting limit exceeded");
        Object value = switch (type) {
            case END -> null;
            case BYTE -> in.readByte(); case SHORT -> in.readShort(); case INT -> in.readInt(); case LONG -> in.readLong();
            case FLOAT -> in.readFloat(); case DOUBLE -> in.readDouble(); case STRING -> readNbtString(in);
            case BYTE_ARRAY -> { int n = length(in.readInt()); byte[] a=in.readNBytes(n); if(a.length!=n)throw new EOFException("Truncated NBT byte array"); yield a; }
            case INT_ARRAY -> { int n = length(in.readInt()); int[] a = new int[n]; for (int i=0;i<n;i++) a[i]=in.readInt(); yield a; }
            case LONG_ARRAY -> { int n = length(in.readInt()); long[] a = new long[n]; for (int i=0;i<n;i++) a[i]=in.readLong(); yield a; }
            case LIST -> { Type element=Type.fromId(in.readUnsignedByte()); int n=length(in.readInt()); if(element==Type.END && n>0) throw new IOException("Non-empty list cannot use TAG_End"); List<Tag> list=new ArrayList<>(n); for(int i=0;i<n;i++) list.add(readPayload("",element,in,depth+1)); yield list; }
            case COMPOUND -> { List<Tag> children=new ArrayList<>(); while(true) { Type child=Type.fromId(in.readUnsignedByte()); if(child==Type.END) break; children.add(readPayload(readNbtString(in),child,in,depth+1)); if(children.size()>MAX_ARRAY_LENGTH)throw new IOException("NBT compound is too large"); } yield children; }
        };
        if (value == null && type != Type.END) throw new EOFException("Truncated NBT byte array");
        return new Tag(name,type,value);
    }
    private void writePayload(Tag tag, DataOutputStream out, int depth) throws IOException {
        if (depth > 512) throw new IOException("NBT nesting limit exceeded");
        switch (tag.type()) {
            case END -> { }
            case BYTE -> out.writeByte(((Number)tag.value()).byteValue()); case SHORT -> out.writeShort(((Number)tag.value()).shortValue());
            case INT -> out.writeInt(((Number)tag.value()).intValue()); case LONG -> out.writeLong(((Number)tag.value()).longValue());
            case FLOAT -> out.writeFloat(((Number)tag.value()).floatValue()); case DOUBLE -> out.writeDouble(((Number)tag.value()).doubleValue());
            case STRING -> writeNbtString(out,(String)tag.value());
            case BYTE_ARRAY -> { byte[] a=(byte[])tag.value(); out.writeInt(a.length); out.write(a); }
            case INT_ARRAY -> { int[] a=(int[])tag.value(); out.writeInt(a.length); for(int v:a)out.writeInt(v); }
            case LONG_ARRAY -> { long[] a=(long[])tag.value(); out.writeInt(a.length); for(long v:a)out.writeLong(v); }
            case LIST -> { List<Tag> list=tag.children(); Type element=list.isEmpty()?Type.END:list.getFirst().type(); out.writeByte(element.id());out.writeInt(list.size());for(Tag child:list)writePayload(child,out,depth+1); }
            case COMPOUND -> { for(Tag child:tag.children()){out.writeByte(child.type().id());writeNbtString(out,child.name());writePayload(child,out,depth+1);} out.writeByte(Type.END.id()); }
        }
    }
    private static int length(int length) throws IOException { if(length<0||length>MAX_ARRAY_LENGTH)throw new IOException("Invalid NBT collection length: "+length);return length; }
    private static String readNbtString(DataInputStream in)throws IOException{int length=in.readUnsignedShort();byte[] bytes=in.readNBytes(length);if(bytes.length!=length)throw new EOFException("Truncated NBT string");try{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();}catch(java.nio.charset.CharacterCodingException e){throw new IOException("Invalid UTF-8 in NBT string",e);}}
    private static void writeNbtString(DataOutputStream out,String value)throws IOException{byte[] bytes=value.getBytes(StandardCharsets.UTF_8);if(bytes.length>65535)throw new IOException("NBT string exceeds 65535 UTF-8 bytes");out.writeShort(bytes.length);out.write(bytes);}
}
