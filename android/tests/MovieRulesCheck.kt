import com.apix.app.ui.Home.Movies.engine.RuleTransforms
fun main() {
 check(RuleTransforms.decode("aHR0cHM6Ly9leGFtcGxlLnRlc3Q", "padding") == "https://example.test")
 check(RuleTransforms.decode("uggcf://rknzcyr.grfg", "rot13") == "https://example.test")
 check(RuleTransforms.decode("tset.elpmaxe//:sptth", "reverse") == "https://example.test")
 check(RuleTransforms.httpUrl("https://example.test/page", "/+ph/video.m3u8?v=a+b") == "https://example.test/+ph/video.m3u8?v=a+b")
 check(RuleTransforms.httpUrl("https://example.test", "javascript:alert(1)") == null)
 val packed = "eval(function(p,a,c,k,e,d){return p;}('0(1)',2,2,'play|video'.split('|'),0,{}))"
 check(RuleTransforms.unpack(packed) == "play(video)")
 println("PASS: Base64 padding, rot13, reverse, signed raw URLs and P.A.C.K.E.R")
}
