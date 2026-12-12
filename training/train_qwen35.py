#!/usr/bin/env python3
"""Experimental BF16 LoRA on a CUDA host. This is not clinical fine-tuning/validation."""
import argparse,json,pathlib,re,importlib.metadata,contextlib

def read(path):
    with open(path,encoding='utf-8') as f:return [json.loads(line) for line in f if line.strip()]

def render_prompt(prompt):
    # Mirrors the single-user-turn QwenTextChatTemplate.kt with enableThinking=false.
    return '<|im_start|>user\n'+prompt.strip()+'<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n'

def prepare(rows,tok,limit):
    from datasets import Dataset
    items=[]
    for r in rows:
        assert [m['role'] for m in r['messages']]==['user','assistant']
        prompt=render_prompt(r['messages'][0]['content']); answer=r['messages'][1]['content'].strip()+'<|im_end|>'
        prefix=tok(prompt,add_special_tokens=False)['input_ids'];tail=tok(answer,add_special_tokens=False)['input_ids']
        if len(prefix)+len(tail)>limit:raise ValueError('Example exceeds context; do not silently truncate evidence or labels')
        items.append({'input_ids':prefix+tail,'attention_mask':[1]*(len(prefix)+len(tail)),'labels':[-100]*len(prefix)+tail})
    return Dataset.from_list(items)

def assess(row,raw):
    kind=row['kind'];gold=row['messages'][1]['content'].strip();raw=raw.strip()
    if kind=='planner':
        try:return 'PASS' if json.loads(raw)==json.loads(gold) else 'FAIL'
        except (ValueError,TypeError):return 'FAIL'
    if kind in ('selection','abstain'):return 'PASS' if raw==gold else 'FAIL'
    lines=[l.strip() for l in raw.splitlines() if l.strip()]
    if not lines or len(lines)>4:return 'FAIL'
    source_count=len(re.findall(r'^\[E\d+\]',row['messages'][0]['content'],flags=re.M))
    for line in lines:
        refs=re.findall(r'\[E([1-9]\d*)\]',line)
        if not refs or any(int(x)>source_count for x in refs) or not re.search(r'(?:\s*\[E[1-9]\d*\])+$',line):return 'FAIL'
    return 'REVIEW' # Format/citations alone cannot establish clinical or semantic accuracy.

def evaluate(model,tok,rows,output,device):
    import torch
    model.eval();results=[]; end=tok.convert_tokens_to_ids('<|im_end|>')
    with torch.inference_mode():
        for r in rows:
            p=tok(render_prompt(r['messages'][0]['content']),return_tensors='pt',add_special_tokens=False).to(device)
            ids=model.generate(**p,max_new_tokens=160,do_sample=False,eos_token_id=end,pad_token_id=tok.pad_token_id,use_cache=True)
            raw=tok.decode(ids[0,p['input_ids'].shape[1]:],skip_special_tokens=True).strip()
            results.append({'group':r['group'],'kind':r['kind'],'status':assess(r,raw),'question':r['messages'][0]['content'],'expected':r['messages'][1]['content'],'output':raw})
    output.write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8');print(output,{s:sum(r['status']==s for r in results) for s in ('PASS','FAIL','REVIEW')})

def main():
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--data',type=pathlib.Path,default=pathlib.Path('seed_data'));p.add_argument('--out',type=pathlib.Path,default=pathlib.Path('qwen35_medical_adapter'));p.add_argument('--model',default='Qwen/Qwen3.5-2B');p.add_argument('--context',type=int,default=2048);p.add_argument('--steps',type=int,default=40);p.add_argument('--export-gguf',action='store_true',help='Optional experimental Q4_0 export after evaluation; verify phone runtime separately');a=p.parse_args()
    if a.out.exists():p.error('Choose a new output directory')
    # Import Unsloth before Transformers to enable the supported patches.
    from unsloth import FastLanguageModel
    import torch
    from transformers import Trainer, TrainingArguments
    if not torch.cuda.is_available() or not torch.cuda.is_bf16_supported():raise RuntimeError('This starter requires a CUDA GPU with BF16 support. Use the official Qwen3.5 notebook or an appropriate GPU environment instead.')
    train=read(a.data/'train.jsonl');test=read(a.data/'holdout.jsonl');assert train and test
    assert not ({r['group'] for r in train}&{r['group'] for r in test}),'Scenario leakage'
    a.out.mkdir(parents=True)
    model,processor=FastLanguageModel.from_pretrained(model_name=a.model,max_seq_length=a.context,load_in_4bit=False,load_in_16bit=True,dtype=torch.bfloat16,full_finetuning=False)
    tok=getattr(processor,'tokenizer',processor)
    if tok.pad_token_id is None:tok.pad_token=tok.eos_token
    # Fail if the chosen model/tokenizer differs from the production ChatML protocol.
    official=tok.apply_chat_template([{'role':'user','content':'template check'}],tokenize=False,add_generation_prompt=True,enable_thinking=False)
    if official!=render_prompt('template check'):raise RuntimeError('Training template differs from GenieX; inspect before training')
    meta={'base_model':a.model,'resolved_commit':getattr(model.config,'_commit_hash',None),'gpu':torch.cuda.get_device_name(0),'context':a.context,'steps':a.steps,'train':len(train),'holdout':len(test),'versions':{n:importlib.metadata.version(n) for n in ('torch','transformers','unsloth','peft','datasets')}}
    (a.out/'manifest.json').write_text(json.dumps(meta,indent=2),encoding='utf-8')
    train_ds=prepare(train,tok,a.context);test_ds=prepare(test,tok,a.context)
    def collate(examples):
        n=max(len(x['input_ids']) for x in examples)
        return {k:torch.tensor([x[k]+[pad]*(n-len(x[k])) for x in examples],dtype=torch.long) for k,pad in [('input_ids',tok.pad_token_id),('attention_mask',0),('labels',-100)]}
    # Evaluate the untouched checkpoint first, then train only the adapter.
    FastLanguageModel.for_inference(model);evaluate(model,tok,test,a.out/'baseline.json',model.device)
    model=FastLanguageModel.get_peft_model(model,r=16,target_modules=['q_proj','k_proj','v_proj','o_proj','gate_proj','up_proj','down_proj'],lora_alpha=16,lora_dropout=0,bias='none',use_gradient_checkpointing='unsloth',random_state=3407,max_seq_length=a.context)
    FastLanguageModel.for_training(model)
    args=TrainingArguments(output_dir=str(a.out/'checkpoints'),per_device_train_batch_size=1,per_device_eval_batch_size=1,gradient_accumulation_steps=4,learning_rate=5e-5,max_steps=a.steps,warmup_ratio=.1,bf16=True,fp16=False,optim='adamw_torch',logging_steps=5,eval_strategy='epoch',save_strategy='epoch',save_total_limit=2,report_to=[],seed=3407,remove_unused_columns=False)
    trainer=Trainer(model=model,args=args,train_dataset=train_ds,eval_dataset=test_ds,data_collator=collate)
    trainer.train();trainer.save_model(str(a.out/'adapter'));tok.save_pretrained(str(a.out/'adapter'))
    FastLanguageModel.for_inference(model);evaluate(model,tok,test,a.out/'tuned.json',model.device)
    if a.export_gguf:
        model.save_pretrained_gguf(str(a.out/'gguf-q4_0'),processor,quantization_method='q4_0')
    print('Review baseline.json and tuned.json before deploying. Structural scores are not clinical validation.')
if __name__=='__main__':main()
